package com.cnu.dormpower.data

import android.content.Context
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class PowerPrefs(context: Context) {

  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
  }

  fun loadSettings(): AppSettings {
    val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
    return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
  }

  fun saveSettings(settings: AppSettings) {
    prefs.edit().putString(KEY_SETTINGS, json.encodeToString(settings)).apply()
  }

  fun loadSnapshot(): DormSnapshot? {
    val raw = prefs.getString(KEY_SNAPSHOT, null) ?: return null
    return runCatching { json.decodeFromString<DormSnapshot>(raw) }.getOrNull()
  }

  fun saveSnapshot(snapshot: DormSnapshot) {
    prefs.edit().putString(KEY_SNAPSHOT, json.encodeToString(snapshot)).apply()
  }

  fun getLastLowAlertKey(): String = prefs.getString(KEY_LOW_ALERT, "").orEmpty()

  fun setLastLowAlertKey(key: String) {
    prefs.edit().putString(KEY_LOW_ALERT, key).apply()
  }

  fun getLastDailyReportDate(): String = prefs.getString(KEY_DAILY_REPORT_DATE, "").orEmpty()

  fun setLastDailyReportDate(date: String) {
    prefs.edit().putString(KEY_DAILY_REPORT_DATE, date).apply()
  }

  companion object {
    private const val PREFS_NAME = "dorm_power_prefs"
    private const val KEY_SETTINGS = "settings_json"
    private const val KEY_SNAPSHOT = "snapshot_json"
    private const val KEY_LOW_ALERT = "low_alert_key"
    private const val KEY_DAILY_REPORT_DATE = "daily_report_date"
  }
}
