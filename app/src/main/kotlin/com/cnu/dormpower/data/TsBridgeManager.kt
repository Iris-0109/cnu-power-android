package com.cnu.dormpower.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URL

data class ActiveTunnel(
  val proxyAddress: String,
  val tailscaleIp: String,
) {
  val javaProxy: Proxy
    get() {
      val host = proxyAddress.substringBefore(':')
      val port = proxyAddress.substringAfter(':').toIntOrNull() ?: 0
      return Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
    }
}

@Serializable
private data class BridgeReadyPayload(
  val ready: Boolean = false,
  val proxy: String = "",
  val ip: String = "",
  val error: String = "",
)

/**
 * Manages an embedded userspace Tailscale (tsnet) HTTP/CONNECT proxy subprocess.
 * Never requests Android VpnService, so it never conflicts with system Tailscale or FlClash.
 */
object TsBridgeManager {

  private val mutex = Mutex()
  private val json = Json { ignoreUnknownKeys = true }

  @Volatile
  private var process: Process? = null

  @Volatile
  private var currentTunnel: ActiveTunnel? = null

  @Volatile
  private var currentConfigSig: String = ""

  private fun stateDir(context: Context): File = File(context.applicationContext.filesDir, "tsnet")

  fun hasSavedState(context: Context): Boolean {
    val dir = stateDir(context)
    return dir.isDirectory && (dir.listFiles()?.isNotEmpty() == true)
  }

  fun isWarm(): Boolean {
    val proc = process
    return currentTunnel != null && proc != null && proc.isAlive
  }

  fun isConfigured(context: Context, settings: AppSettings): Boolean {
    return settings.tunnelEnabled &&
      settings.tunnelUpstream.isNotBlank() &&
      (settings.tunnelAuthKey.isNotBlank() || hasSavedState(context))
  }

  suspend fun resetState(context: Context) = mutex.withLock {
    stopLocked()
    withContext(Dispatchers.IO) {
      stateDir(context).deleteRecursively()
    }
  }

  suspend fun stop() = mutex.withLock {
    stopLocked()
  }

  suspend fun ensureRunning(context: Context, settings: AppSettings): ActiveTunnel = mutex.withLock {
    val sig = "${settings.tunnelUpstream}|${settings.tunnelHostname}|${settings.tunnelAuthKey.trim()}"
    val existing = currentTunnel
    val proc = process
    if (existing != null && proc != null && proc.isAlive && currentConfigSig == sig) {
      if (isHealthy(existing.proxyAddress)) {
        return@withLock existing
      }
    }

    stopLocked()

    withContext(Dispatchers.IO) {
      val bin = File(context.applicationContext.applicationInfo.nativeLibraryDir, "libtsbridge.so")
      if (!bin.exists()) {
        throw IOException("当前设备架构不支持内置通道")
      }
      val dir = stateDir(context).apply { mkdirs() }
      val stateFile = File(dir, "tailscaled.state")
      val key = settings.tunnelAuthKey.trim()
      if (key.isBlank() && !stateFile.exists()) {
        throw IOException("请先在设置中填写 Tailscale 密钥")
      }

      val cmd = mutableListOf(
        bin.absolutePath,
        "-state", dir.absolutePath,
        "-hostname", settings.tunnelHostname.ifBlank { "dorm-power-app" },
        "-upstream", settings.tunnelUpstream.trim(),
        "-listen", "127.0.0.1:0",
      )
      if (key.isNotBlank() && !stateFile.exists()) {
        cmd += listOf("-authkey", key)
      }

      val pb = ProcessBuilder(cmd)
      pb.environment()["HOME"] = dir.absolutePath
      pb.environment()["TMPDIR"] = context.applicationContext.cacheDir.absolutePath
      pb.environment()["TS_DISABLE_PORTMAPPER"] = "1"
      pb.environment()["TS_DISABLE_UPNP"] = "1"
      pb.environment()["TS_NO_LOGS_NO_SUPPORT"] = "true"
      pb.redirectErrorStream(false)

      val started = pb.start()
      process = started

      // Drain stderr asynchronously so subprocess never blocks on full pipe
      Thread {
        runCatching {
          started.errorStream.bufferedReader().use { r ->
            while (r.readLine() != null) { /* discard */ }
          }
        }
      }.apply { isDaemon = true }.start()

      val reader = BufferedReader(InputStreamReader(started.inputStream))
      val firstLine = reader.readLine()
        ?: run {
          stopLocked()
          throw IOException("内置通道启动失败，请检查密钥与网络")
        }

      val payload = runCatching { json.decodeFromString<BridgeReadyPayload>(firstLine) }
        .getOrElse {
          stopLocked()
          throw IOException("内置通道响应异常")
        }

      if (!payload.ready || payload.proxy.isBlank()) {
        stopLocked()
        throw IOException(payload.error.ifBlank { "内置通道连接失败" })
      }

      val active = ActiveTunnel(
        proxyAddress = payload.proxy,
        tailscaleIp = payload.ip,
      )
      currentTunnel = active
      currentConfigSig = sig
      active
    }
  }

  private fun isHealthy(proxyAddress: String): Boolean {
    return runCatching {
      val conn = (URL("http://$proxyAddress/__tsbridge/status").openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
        connectTimeout = 1500
        readTimeout = 1500
      }
      try {
        conn.responseCode == 200
      } finally {
        conn.disconnect()
      }
    }.getOrDefault(false)
  }

  private fun stopLocked() {
    runCatching { process?.outputStream?.close() }
    runCatching { process?.destroy() }
    process = null
    currentTunnel = null
    currentConfigSig = ""
  }
}
