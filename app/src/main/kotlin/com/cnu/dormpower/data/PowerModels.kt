package com.cnu.dormpower.data

import kotlinx.serialization.Serializable

@Serializable
data class MeterConfig(
  val label: String,
  val uid: String,
  val payId: Int,
  val password: String = "000000",
)

@Serializable
data class RoomConfig(
  val campus: String = "北一区",
  val building: String = "甲A楼",
  val floor: String = "5",
  val room: String = "512",
  val lighting: MeterConfig = MeterConfig(label = "照明", uid = "100202011821", payId = 1186),
  val ac: MeterConfig = MeterConfig(label = "空调", uid = "100208010937", payId = 2869),
) {
  val shortTitle: String
    get() = "$building $room"

  val fullTitle: String
    get() = "$campus · $building $room"
}

@Serializable
enum class ThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
}

@Serializable
data class AppSettings(
  val room: RoomConfig = RoomConfig(),
  val alertEnabled: Boolean = true,
  val alertThreshold: Int = 5,
  val dailyReportEnabled: Boolean = true,
  val dailyReportHour: Int = 8,
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val tunnelEnabled: Boolean = true,
  val tunnelAuthKey: String = "",
  val tunnelUpstream: String = "100.72.213.55:18080",
  val tunnelHostname: String = "dorm-power-app",
)

@Serializable
data class DailyUsage(
  val date: String,
  val kwh: Double?,
)

@Serializable
data class PurchaseRecord(
  val time: String,
  val kwh: String,
  val amount: String,
  val channel: String = "",
)

@Serializable
data class MeterSnapshot(
  val label: String,
  val uid: String,
  val payId: Int,
  val address: String = "",
  val remain: Double = 0.0,
  val price: Double = 0.5003,
  val ct: Int = 1,
  val payStatus: Int = 1,
  val readingTime: String = "",
  val dailyUsages: List<DailyUsage> = emptyList(),
  val purchases: List<PurchaseRecord> = emptyList(),
) {
  private val validUsages: List<Double>
    get() = dailyUsages.mapNotNull { it.kwh }

  val avg7Days: Double
    get() {
      val list = validUsages.takeLast(7)
      return if (list.isEmpty()) 0.0 else list.average()
    }

  val avg30Days: Double
    get() {
      val list = validUsages
      return if (list.isEmpty()) 0.0 else list.average()
    }

  val max30Days: Double
    get() = validUsages.maxOrNull() ?: 0.0

  val total30Days: Double
    get() = validUsages.sum()

  val estimatedDays: Int?
    get() {
      val rate = if (avg7Days > 0.05) avg7Days else avg30Days
      return if (rate > 0.05) (remain / rate).toInt().coerceAtLeast(0) else null
    }

  val payStatusText: String
    get() = when (payStatus) {
      0 -> "正在加电"
      1 -> "加电成功"
      2 -> "等待加电"
      else -> "状态未知"
    }

  val formattedRemain: String
    get() = if (remain % 1.0 == 0.0) remain.toInt().toString() else "%.1f".format(remain)
}

@Serializable
data class DormSnapshot(
  val lighting: MeterSnapshot? = null,
  val ac: MeterSnapshot? = null,
  val updatedAtEpochMs: Long = 0L,
) {
  val hasData: Boolean
    get() = lighting != null || ac != null

  val readingTime: String
    get() = (lighting?.readingTime?.ifBlank { null } ?: ac?.readingTime.orEmpty())
}

@Serializable
data class QueryIdEntry(
  val campus: String = "",
  val building: String = "",
  val floor: String = "",
  val room: String = "",
  val address: String = "",
  val meterNo: String = "",
  val identityNo: String = "",
)

@Serializable
data class CnuIdName(
  val id: Int,
  val name: String,
)

@Serializable
data class CnuMeterInfo(
  val id: Int,
  val meterNo: String = "",
  val room: String = "",
  val name: String = "",
  val address: String = "",
  val payStatus: Int = 1,
  val readingTime: String = "",
  val remain: Double = 0.0,
  val ct: Int = 1,
  val price: Double = 0.5003,
)
