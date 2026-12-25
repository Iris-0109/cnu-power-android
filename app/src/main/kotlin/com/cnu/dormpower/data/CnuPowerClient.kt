package com.cnu.dormpower.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class AutoFetchResult<T>(
  val data: T,
  val usedTunnel: Boolean,
  val tunnelProxyAddress: String? = null,
)

@Serializable
private data class RouterFastResponse(
  val ok: Boolean = false,
  val ts: Long = 0L,
  val lighting: RouterFastMeter? = null,
  val ac: RouterFastMeter? = null,
)

@Serializable
private data class RouterFastMeter(
  val meter: CnuMeterInfo? = null,
  val html: RouterFastHtml? = null,
)

@Serializable
private data class RouterFastHtml(
  val remain: Double? = null,
  val reading_time: String = "",
  val dates: List<String> = emptyList(),
  val values: List<Double?> = emptyList(),
  val purchases: List<List<String>> = emptyList(),
)

object CnuPowerClient {

  private const val BASE_URL = "https://hdgygd.cnu.edu.cn"
  private const val DEFAULT_TIMEOUT_MS = 12_000
  private const val DIRECT_FAST_TIMEOUT_MS = 1_500
  private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/130.0 Mobile"

  val campusMap: List<Pair<Int, String>> = listOf(
    1 to "校本部",
    2 to "北一区",
    3 to "北二区",
    4 to "东一区",
    5 to "东二区",
    6 to "北三区",
  )

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
  }

  private val cutoffRegex = Regex("""\[截止\s*([^\]]+)]""")
  private val tspanRegex = Regex("""<tspan[^>]*>([^<]*)</tspan>""")
  private val xAxisRegex = Regex("""xAxis\s*:\s*\{\s*data\s*:\s*(\[[^\]]+])""")
  private val seriesRegex = Regex("""name\s*:\s*'电量'[\s\S]*?data\s*:\s*(\[[^\]]+])""")
  private val rowRegex = Regex("""<tr[^>]*>([\s\S]*?)</tr>""", RegexOption.IGNORE_CASE)
  private val cellRegex = Regex("""<td[^>]*>([\s\S]*?)</td>""", RegexOption.IGNORE_CASE)
  private val htmlTagRegex = Regex("""<[^>]+>""")

  fun goPayUrl(orderNo: String): String {
    val encoded = URLEncoder.encode(orderNo.trim(), StandardCharsets.UTF_8.name())
    return "$BASE_URL/CnuPay/GoPay?orderNo=$encoded"
  }

  /**
   * True when device is purely on cellular (5G/4G) without Wi-Fi/Ethernet, so we skip
   * wasting seconds probing campus-only direct URLs.
   */
  internal fun isCellularOnly(context: Context): Boolean {
    return runCatching {
      val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
      val net = cm.activeNetwork ?: return false
      val caps = cm.getNetworkCapabilities(net) ?: return false
      val hasCell = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
      val hasWifiOrEth = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
      hasCell && !hasWifiOrEth
    }.getOrDefault(false)
  }

  private fun shouldPreferTunnelImmediately(context: Context, settings: AppSettings): Boolean {
    if (!TsBridgeManager.isConfigured(context, settings)) return false
    return isCellularOnly(context) || TsBridgeManager.isWarm()
  }

  /**
   * Smart campus/off-campus fetcher:
   * - On 5G cellular (or warm tunnel): skips direct timeout completely and uses single-RTT router aggregator.
   * - On campus Wi-Fi: direct parallel fetch in <1s.
   * - On off-campus Wi-Fi: fast 1.5s fallback to single-RTT router aggregator.
   */
  suspend fun fetchDormAuto(
    context: Context,
    settings: AppSettings,
    forceLive: Boolean = false,
  ): AutoFetchResult<DormSnapshot> {
    val canTunnel = TsBridgeManager.isConfigured(context, settings)

    if (!shouldPreferTunnelImmediately(context, settings)) {
      val directTimeout = if (canTunnel) DIRECT_FAST_TIMEOUT_MS else DEFAULT_TIMEOUT_MS
      val directResult = runCatching { fetchDorm(settings.room, proxy = null, timeoutMs = directTimeout) }
      directResult.onSuccess { snap ->
        return AutoFetchResult(data = snap, usedTunnel = false)
      }
      if (!canTunnel) {
        throw directResult.exceptionOrNull() ?: IOException("无法连接学校电表服务")
      }
    }

    val tunnel = TsBridgeManager.ensureRunning(context, settings)

    // Fast path: 1 single WireGuard-encrypted HTTP GET to dorm-router /cgi-bin/power-fast
    val fastSnap = runCatching {
      fetchDormViaRouterFast(tunnel.proxyAddress, settings.room, forceLive)
    }.getOrNull()
    if (fastSnap != null) {
      return AutoFetchResult(
        data = fastSnap,
        usedTunnel = true,
        tunnelProxyAddress = tunnel.proxyAddress,
      )
    }

    // Fallback: direct SOCKS5 proxying through dorm-router microsocks
    val proxied = fetchDorm(settings.room, proxy = tunnel.javaProxy, timeoutMs = 15_000)
    return AutoFetchResult(
      data = proxied,
      usedTunnel = true,
      tunnelProxyAddress = tunnel.proxyAddress,
    )
  }

  private suspend fun fetchDormViaRouterFast(
    proxyAddress: String,
    room: RoomConfig,
    forceLive: Boolean,
  ): DormSnapshot = withContext(Dispatchers.IO) {
    val q = buildString {
      append("l_uid=").append(URLEncoder.encode(room.lighting.uid, "UTF-8"))
      append("&l_pid=").append(room.lighting.payId)
      append("&l_pwd=").append(URLEncoder.encode(room.lighting.password, "UTF-8"))
      append("&a_uid=").append(URLEncoder.encode(room.ac.uid, "UTF-8"))
      append("&a_pid=").append(room.ac.payId)
      append("&a_pwd=").append(URLEncoder.encode(room.ac.password, "UTF-8"))
      append("&live=").append(if (forceLive) "1" else "0")
    }
    val body = httpGet("http://$proxyAddress/__router/power-fast?$q", proxy = Proxy.NO_PROXY, timeoutMs = 15_000)
    val parsed = json.decodeFromString<RouterFastResponse>(body)
    if (!parsed.ok) throw IOException("路由聚合接口返回异常")

    val lighting = parsed.lighting?.let { toMeterSnapshot(room.lighting, it) }
    val ac = parsed.ac?.let { toMeterSnapshot(room.ac, it) }
    if (lighting == null && ac == null) {
      throw IOException("路由聚合未返回电表数据")
    }
    DormSnapshot(
      lighting = lighting,
      ac = ac,
      updatedAtEpochMs = System.currentTimeMillis(),
    )
  }

  private fun toMeterSnapshot(cfg: MeterConfig, raw: RouterFastMeter): MeterSnapshot? {
    val m = raw.meter
    val h = raw.html
    if (m == null && (h == null || h.remain == null)) return null

    val usages = if (h != null && h.dates.isNotEmpty()) {
      val n = minOf(h.dates.size, h.values.size)
      (0 until n).map { i -> DailyUsage(date = h.dates[i], kwh = h.values[i]) }
    } else {
      emptyList()
    }

    val purchases = h?.purchases.orEmpty().mapNotNull { row ->
      if (row.size >= 3) {
        PurchaseRecord(
          time = formatPurchaseTime(row[0]),
          kwh = row[1],
          amount = row[2].replace(" ", ""),
        )
      } else {
        null
      }
    }

    val rawRt = m?.readingTime?.ifBlank { null } ?: h?.reading_time.orEmpty()
    return MeterSnapshot(
      label = cfg.label,
      uid = cfg.uid,
      payId = cfg.payId,
      address = m?.address?.trim().orEmpty(),
      remain = m?.remain ?: h?.remain ?: 0.0,
      price = m?.price?.takeIf { it > 0 } ?: 0.5003,
      ct = m?.ct?.takeIf { it > 0 } ?: 1,
      payStatus = m?.payStatus ?: 1,
      readingTime = formatReadingTime(rawRt),
      dailyUsages = usages,
      purchases = purchases,
    )
  }

  suspend fun createPayOrderAuto(
    context: Context,
    settings: AppSettings,
    payId: Int,
    writePower: Int,
  ): AutoFetchResult<String> {
    val canTunnel = TsBridgeManager.isConfigured(context, settings)

    if (!shouldPreferTunnelImmediately(context, settings)) {
      val directTimeout = if (canTunnel) DIRECT_FAST_TIMEOUT_MS else DEFAULT_TIMEOUT_MS
      val direct = runCatching { createPayOrder(payId, writePower, proxy = null, timeoutMs = directTimeout) }
      direct.onSuccess { orderNo ->
        return AutoFetchResult(data = orderNo, usedTunnel = false)
      }
      if (!canTunnel) {
        throw direct.exceptionOrNull() ?: IOException("无法连接校园支付下单接口")
      }
    }

    val tunnel = TsBridgeManager.ensureRunning(context, settings)
    val orderNo = createPayOrder(payId, writePower, proxy = tunnel.javaProxy, timeoutMs = 15_000)
    return AutoFetchResult(
      data = orderNo,
      usedTunnel = true,
      tunnelProxyAddress = tunnel.proxyAddress,
    )
  }

  suspend fun fetchAllQueryIdsAuto(
    context: Context,
    settings: AppSettings,
  ): List<QueryIdEntry> {
    val canTunnel = TsBridgeManager.isConfigured(context, settings)
    if (!shouldPreferTunnelImmediately(context, settings)) {
      val direct = runCatching {
        fetchAllQueryIds(proxy = null, timeoutMs = if (canTunnel) DIRECT_FAST_TIMEOUT_MS else DEFAULT_TIMEOUT_MS)
      }
      direct.onSuccess { return it }
      if (!canTunnel) throw direct.exceptionOrNull() ?: IOException("房间列表加载失败")
    }
    val tunnel = TsBridgeManager.ensureRunning(context, settings)
    return fetchAllQueryIds(proxy = tunnel.javaProxy, timeoutMs = 15_000)
  }

  suspend fun resolveRoomConfigAuto(
    context: Context,
    settings: AppSettings,
    campus: String,
    building: String,
    floor: String,
    room: String,
    queryEntries: List<QueryIdEntry>,
  ): RoomConfig {
    val canTunnel = TsBridgeManager.isConfigured(context, settings)
    if (!shouldPreferTunnelImmediately(context, settings)) {
      val direct = runCatching {
        resolveRoomConfig(
          campus, building, floor, room, queryEntries,
          proxy = null,
          timeoutMs = if (canTunnel) DIRECT_FAST_TIMEOUT_MS else DEFAULT_TIMEOUT_MS,
        )
      }
      direct.onSuccess { return it }
      if (!canTunnel) throw direct.exceptionOrNull() ?: IOException("切换宿舍失败")
    }
    val tunnel = TsBridgeManager.ensureRunning(context, settings)
    return resolveRoomConfig(campus, building, floor, room, queryEntries, proxy = tunnel.javaProxy, timeoutMs = 15_000)
  }

  suspend fun fetchDorm(
    room: RoomConfig,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): DormSnapshot = coroutineScope {
    val lightingDeferred = async { runCatching { fetchMeter(room.lighting, proxy, timeoutMs) }.getOrNull() }
    val acDeferred = async { runCatching { fetchMeter(room.ac, proxy, timeoutMs) }.getOrNull() }
    val lighting = lightingDeferred.await()
    val ac = acDeferred.await()
    if (lighting == null && ac == null) {
      throw IOException("无法连接学校电表服务，请检查校园网或内置通道")
    }
    DormSnapshot(
      lighting = lighting,
      ac = ac,
      updatedAtEpochMs = System.currentTimeMillis(),
    )
  }

  suspend fun fetchMeter(
    config: MeterConfig,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): MeterSnapshot = coroutineScope {
    val meterDeferred = async(Dispatchers.IO) {
      if (config.payId > 0) runCatching { fetchCnuPayMeter(config.payId, proxy, timeoutMs) }.getOrNull() else null
    }
    val htmlDeferred = async(Dispatchers.IO) {
      if (config.uid.isNotBlank()) runCatching { fetchQueryPowerHtml(config.uid, config.password, proxy, timeoutMs) }.getOrNull() else null
    }

    val meterInfo = meterDeferred.await()
    val powerHtml = htmlDeferred.await()

    if (meterInfo == null && powerHtml == null) {
      throw IOException("电表 ${config.label} 获取失败")
    }

    val parsed = powerHtml?.let { parseQueryPowerHtml(it) }
    val remain = meterInfo?.remain ?: parsed?.remain ?: 0.0
    val rawReadingTime = meterInfo?.readingTime?.ifBlank { null } ?: parsed?.readingTime.orEmpty()

    MeterSnapshot(
      label = config.label,
      uid = config.uid,
      payId = config.payId,
      address = meterInfo?.address?.trim().orEmpty(),
      remain = remain,
      price = meterInfo?.price?.takeIf { it > 0 } ?: 0.5003,
      ct = meterInfo?.ct?.takeIf { it > 0 } ?: 1,
      payStatus = meterInfo?.payStatus ?: 1,
      readingTime = formatReadingTime(rawReadingTime),
      dailyUsages = parsed?.dailyUsages ?: emptyList(),
      purchases = parsed?.purchases ?: emptyList(),
    )
  }

  suspend fun fetchCnuPayMeter(
    payId: Int,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): CnuMeterInfo = withContext(Dispatchers.IO) {
    val body = httpGet("$BASE_URL/CnuPay/Meter?id=$payId", proxy, timeoutMs)
    json.decodeFromString<CnuMeterInfo>(body)
  }

  suspend fun createPayOrder(
    payId: Int,
    writePower: Int,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): String = withContext(Dispatchers.IO) {
    require(payId > 0) { "电表未绑定支付编号，请在设置中重新选择宿舍" }
    require(writePower > 0) { "购电量必须大于 0" }
    val form = "id=$payId&writePower=$writePower"
    val response = httpPost("$BASE_URL/CnuPay/Pay", form, proxy, timeoutMs).trim().trim('"')
    if (response.isBlank()) {
      throw IOException("未获取到支付订单号")
    }
    response
  }

  suspend fun fetchAllQueryIds(
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): List<QueryIdEntry> = withContext(Dispatchers.IO) {
    val body = httpGet("$BASE_URL/Pub/QueryIdData?refresh=false", proxy, timeoutMs)
    json.decodeFromString<List<QueryIdEntry>>(body)
  }

  suspend fun fetchPayBuildings(
    campusId: Int,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): List<CnuIdName> = withContext(Dispatchers.IO) {
    val body = httpGet("$BASE_URL/CnuPay/Buildings?compusId=$campusId", proxy, timeoutMs)
    json.decodeFromString<List<CnuIdName>>(body)
  }

  suspend fun fetchPayRooms(
    buildingId: Int,
    floor: String,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): List<CnuIdName> = withContext(Dispatchers.IO) {
    val encodedFloor = URLEncoder.encode(floor, StandardCharsets.UTF_8.name())
    val body = httpGet("$BASE_URL/CnuPay/Rooms?buildingId=$buildingId&floor=$encodedFloor", proxy, timeoutMs)
    json.decodeFromString<List<CnuIdName>>(body)
  }

  suspend fun fetchPayMetersOfRoom(
    roomId: Int,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): List<CnuIdName> = withContext(Dispatchers.IO) {
    val body = httpGet("$BASE_URL/CnuPay/MetersOfRoom?id=$roomId", proxy, timeoutMs)
    json.decodeFromString<List<CnuIdName>>(body)
  }

  suspend fun resolveRoomConfig(
    campus: String,
    building: String,
    floor: String,
    room: String,
    queryEntries: List<QueryIdEntry>,
    proxy: Proxy? = null,
    timeoutMs: Int = DEFAULT_TIMEOUT_MS,
  ): RoomConfig = withContext(Dispatchers.IO) {
    val roomEntries = queryEntries.filter {
      it.campus == campus && it.building == building && it.floor == floor && it.room == room
    }
    if (roomEntries.isEmpty()) {
      throw IOException("未找到该房间的电表信息")
    }

    val payMeters: List<CnuIdName> = runCatching {
      val campusId = campusMap.firstOrNull { it.second == campus }?.first ?: return@runCatching emptyList()
      val buildings = fetchPayBuildings(campusId, proxy, timeoutMs)
      val matchedBld = buildings.firstOrNull { it.name.trim() == building.trim() } ?: return@runCatching emptyList()
      val rooms = fetchPayRooms(matchedBld.id, floor, proxy, timeoutMs)
      val matchedRoom = rooms.firstOrNull { it.name.trim() == room.trim() } ?: return@runCatching emptyList()
      fetchPayMetersOfRoom(matchedRoom.id, proxy, timeoutMs)
    }.getOrDefault(emptyList())

    fun findPayId(entry: QueryIdEntry): Int {
      val suffix = entry.meterNo.trim().ifBlank { entry.identityNo.takeLast(4) }
      val exact = payMeters.firstOrNull { it.name.contains(suffix) }
      if (exact != null) return exact.id
      val byAddr = payMeters.firstOrNull { it.name.contains(entry.address) }
      return byAddr?.id ?: 0
    }

    val acEntry = roomEntries.firstOrNull { it.address.contains("空调") }
    val lightingEntry = roomEntries.firstOrNull { !it.address.contains("空调") } ?: roomEntries.first()

    val lightingConfig = MeterConfig(
      label = "照明",
      uid = lightingEntry.identityNo,
      payId = findPayId(lightingEntry),
    )
    val acConfig = if (acEntry != null) {
      MeterConfig(
        label = "空调",
        uid = acEntry.identityNo,
        payId = findPayId(acEntry),
      )
    } else {
      MeterConfig(label = "空调", uid = "", payId = 0)
    }

    RoomConfig(
      campus = campus,
      building = building,
      floor = floor,
      room = room,
      lighting = lightingConfig,
      ac = acConfig,
    )
  }

  private fun openConn(url: String, proxy: Proxy?): HttpURLConnection {
    val u = URL(url)
    return (if (proxy != null) u.openConnection(proxy) else u.openConnection()) as HttpURLConnection
  }

  private fun fetchQueryPowerHtml(
    uid: String,
    password: String,
    proxy: Proxy?,
    timeoutMs: Int,
  ): String {
    val loginConn = openConn("$BASE_URL/Pub/Login", proxy).apply {
      requestMethod = "POST"
      connectTimeout = timeoutMs
      readTimeout = timeoutMs
      instanceFollowRedirects = false
      doOutput = true
      setRequestProperty("User-Agent", USER_AGENT)
      setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
      setRequestProperty("X-Requested-With", "XMLHttpRequest")
    }

    val form = "uid=${URLEncoder.encode(uid, "UTF-8")}&passwd=${URLEncoder.encode(password, "UTF-8")}"
    val cookies = try {
      loginConn.outputStream.use { it.write(form.toByteArray(StandardCharsets.UTF_8)) }
      val code = loginConn.responseCode
      if (code !in 200..399) {
        throw IOException("电表登录失败 ($code)")
      }
      val rawCookies = loginConn.headerFields["Set-Cookie"]
        ?: loginConn.headerFields["set-cookie"]
        ?: emptyList()
      rawCookies.mapNotNull { it.substringBefore(';').trim().takeIf(String::isNotBlank) }
    } finally {
      loginConn.disconnect()
    }

    if (cookies.isEmpty()) {
      throw IOException("未获取到电表查询会话")
    }

    val queryConn = openConn("$BASE_URL/Pub/QueryPower", proxy).apply {
      requestMethod = "GET"
      connectTimeout = timeoutMs
      readTimeout = timeoutMs
      setRequestProperty("User-Agent", USER_AGENT)
      setRequestProperty("Cookie", cookies.joinToString("; "))
      setRequestProperty("Cache-Control", "no-cache")
    }
    return try {
      val code = queryConn.responseCode
      if (code !in 200..299) {
        throw IOException("电表数据读取失败 ($code)")
      }
      queryConn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } finally {
      queryConn.disconnect()
    }
  }

  private fun httpGet(url: String, proxy: Proxy?, timeoutMs: Int): String {
    val conn = openConn(url, proxy).apply {
      requestMethod = "GET"
      connectTimeout = timeoutMs
      readTimeout = timeoutMs
      setRequestProperty("User-Agent", USER_AGENT)
      setRequestProperty("Cache-Control", "no-cache")
    }
    return try {
      val code = conn.responseCode
      if (code !in 200..299) {
        throw IOException("请求失败 ($code)")
      }
      conn.inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
    } finally {
      conn.disconnect()
    }
  }

  private fun httpPost(url: String, formBody: String, proxy: Proxy?, timeoutMs: Int): String {
    val conn = openConn(url, proxy).apply {
      requestMethod = "POST"
      connectTimeout = timeoutMs
      readTimeout = timeoutMs
      doOutput = true
      setRequestProperty("User-Agent", USER_AGENT)
      setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
      setRequestProperty("X-Requested-With", "XMLHttpRequest")
    }
    return try {
      conn.outputStream.use { it.write(formBody.toByteArray(StandardCharsets.UTF_8)) }
      val code = conn.responseCode
      val stream = if (code in 200..299) conn.inputStream else conn.errorStream
      val text = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
      if (code !in 200..299) {
        throw IOException(text.ifBlank { "下单失败 ($code)" })
      }
      text
    } finally {
      conn.disconnect()
    }
  }

  internal data class ParsedQueryPower(
    val remain: Double?,
    val readingTime: String,
    val dailyUsages: List<DailyUsage>,
    val purchases: List<PurchaseRecord>,
  )

  internal fun parseQueryPowerHtml(html: String): ParsedQueryPower {
    val readingTime = cutoffRegex.find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    val remain = tspanRegex.findAll(html)
      .map { it.groupValues[1].trim() }
      .firstOrNull { it.isNotEmpty() }
      ?.toDoubleOrNull()

    val datesJson = xAxisRegex.find(html)?.groupValues?.getOrNull(1)
    val valuesJson = seriesRegex.find(html)?.groupValues?.getOrNull(1)
    val dailyUsages = if (datesJson != null && valuesJson != null) {
      runCatching {
        val dates = json.parseToJsonElement(datesJson).jsonArray
        val values = json.parseToJsonElement(valuesJson).jsonArray
        buildList {
          val count = minOf(dates.size, values.size)
          for (i in 0 until count) {
            val date = dates[i].jsonPrimitive.content
            val vEl = values[i]
            val kwh = if (vEl is JsonNull) null else vEl.jsonPrimitive.doubleOrNull
            add(DailyUsage(date = date, kwh = kwh))
          }
        }
      }.getOrDefault(emptyList())
    } else {
      emptyList()
    }

    val purchases = rowRegex.findAll(html)
      .drop(1)
      .mapNotNull { rowMatch ->
        val cells = cellRegex.findAll(rowMatch.groupValues[1])
          .map { cleanHtml(it.groupValues[1]) }
          .toList()
        if (cells.size >= 3) {
          PurchaseRecord(
            time = formatPurchaseTime(cells[0]),
            kwh = cells[1],
            amount = cells[2].replace(" ", ""),
            channel = cells.getOrElse(3) { "" },
          )
        } else {
          null
        }
      }
      .take(5)
      .toList()

    return ParsedQueryPower(
      remain = remain,
      readingTime = readingTime,
      dailyUsages = dailyUsages,
      purchases = purchases,
    )
  }

  private fun cleanHtml(raw: String): String {
    return htmlTagRegex.replace(raw, "")
      .replace("&nbsp;", " ")
      .replace("&yen;", "¥")
      .replace("&#xA5;", "¥")
      .trim()
  }

  private fun formatPurchaseTime(raw: String): String {
    val match = Regex("""(\d{4})年(\d{2})月(\d{2})日\s*(\d{2}:\d{2})""").find(raw)
    return if (match != null) {
      "${match.groupValues[2]}/${match.groupValues[3]} ${match.groupValues[4]}"
    } else {
      raw
    }
  }

  internal fun formatReadingTime(raw: String): String {
    if (raw.isBlank()) return ""
    val m = Regex("""\d{4}[-/](\d{1,2})[-/](\d{1,2})[T\s](\d{1,2}):(\d{2})""").find(raw)
    return if (m != null) {
      val mm = m.groupValues[1].padStart(2, '0')
      val dd = m.groupValues[2].padStart(2, '0')
      val hh = m.groupValues[3].padStart(2, '0')
      val min = m.groupValues[4]
      "$mm/$dd $hh:$min"
    } else {
      raw
    }
  }
}
