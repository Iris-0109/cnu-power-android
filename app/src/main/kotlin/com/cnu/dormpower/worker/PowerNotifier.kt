package com.cnu.dormpower.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cnu.dormpower.MainActivity
import com.cnu.dormpower.R
import com.cnu.dormpower.data.AppSettings
import com.cnu.dormpower.data.DormSnapshot
import com.cnu.dormpower.data.PowerPrefs
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object PowerNotifier {

  const val CHANNEL_LOW_ALERT = "low_power_alert"
  const val CHANNEL_DAILY_REPORT = "daily_report"
  private const val NOTIF_ID_LOW = 1001
  private const val NOTIF_ID_DAILY = 1002
  private const val NOTIF_ID_TEST = 1003

  fun ensureChannels(context: Context) {
    val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    val lowChannel = NotificationChannel(
      CHANNEL_LOW_ALERT,
      "低电量预警",
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      description = "宿舍电量低于预警阈值时提醒"
    }

    val dailyChannel = NotificationChannel(
      CHANNEL_DAILY_REPORT,
      "每日速报",
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      description = "每日宿舍剩余电量简报"
    }

    mgr.createNotificationChannel(lowChannel)
    mgr.createNotificationChannel(dailyChannel)
  }

  fun evaluateAndNotify(
    context: Context,
    settings: AppSettings,
    snapshot: DormSnapshot,
    prefs: PowerPrefs,
  ) {
    if (!canNotify(context)) return
    ensureChannels(context)

    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val lighting = snapshot.lighting
    val ac = snapshot.ac

    // 1. Low-power alert (default <= 5 kWh)
    if (settings.alertEnabled) {
      val threshold = settings.alertThreshold
      val lowParts = buildList {
        if (lighting != null && lighting.remain <= threshold) {
          add("${lighting.label} ${lighting.formattedRemain}度")
        }
        if (ac != null && ac.remain <= threshold) {
          add("${ac.label} ${ac.formattedRemain}度")
        }
      }
      if (lowParts.isNotEmpty()) {
        val signature = "${today}_${lighting?.remain?.toInt()}_${ac?.remain?.toInt()}"
        if (prefs.getLastLowAlertKey() != signature) {
          val body = "${lowParts.joinToString(" · ")}，请及时购电"
          val preferAc = (lighting == null || lighting.remain > threshold) && (ac != null && ac.remain <= threshold)
          notify(
            context = context,
            channelId = CHANNEL_LOW_ALERT,
            notifId = NOTIF_ID_LOW,
            title = "${settings.room.shortTitle} 低电量预警",
            body = body,
            highPriority = true,
            includeRechargeAction = true,
            rechargeAc = preferAc,
          )
          prefs.setLastLowAlertKey(signature)
        }
      }
    }

    // 2. Daily report (once per day after configured hour)
    if (settings.dailyReportEnabled) {
      val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
      if (hour >= settings.dailyReportHour && prefs.getLastDailyReportDate() != today) {
        val summary = buildSummaryLine(snapshot)
        if (summary.isNotBlank()) {
          notify(
            context = context,
            channelId = CHANNEL_DAILY_REPORT,
            notifId = NOTIF_ID_DAILY,
            title = "${settings.room.shortTitle} 电量速报",
            body = summary,
            highPriority = false,
            includeRechargeAction = false,
            rechargeAc = false,
          )
          prefs.setLastDailyReportDate(today)
        }
      }
    }
  }

  fun sendTestNotification(
    context: Context,
    settings: AppSettings,
    snapshot: DormSnapshot?,
  ) {
    if (!canNotify(context)) return
    ensureChannels(context)
    val body = snapshot?.let(::buildSummaryLine)?.ifBlank { null }
      ?: "照明 -- 度 · 空调 -- 度"
    notify(
      context = context,
      channelId = CHANNEL_DAILY_REPORT,
      notifId = NOTIF_ID_TEST,
      title = "${settings.room.shortTitle} 电量通知正常",
      body = body,
      highPriority = false,
      includeRechargeAction = true,
      rechargeAc = false,
    )
  }

  private fun buildSummaryLine(snapshot: DormSnapshot): String {
    val parts = buildList {
      snapshot.lighting?.let { m ->
        val days = m.estimatedDays?.let { "约${it}天" }
        add(if (days != null) "${m.label} ${m.formattedRemain}度($days)" else "${m.label} ${m.formattedRemain}度")
      }
      snapshot.ac?.let { m ->
        val days = m.estimatedDays?.let { "约${it}天" }
        add(if (days != null) "${m.label} ${m.formattedRemain}度($days)" else "${m.label} ${m.formattedRemain}度")
      }
    }
    return parts.joinToString(" · ")
  }

  private fun notify(
    context: Context,
    channelId: String,
    notifId: Int,
    title: String,
    body: String,
    highPriority: Boolean,
    includeRechargeAction: Boolean,
    rechargeAc: Boolean,
  ) {
    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    val openPending = PendingIntent.getActivity(
      context,
      notifId,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val builder = NotificationCompat.Builder(context, channelId)
      .setSmallIcon(R.drawable.ic_bolt_small)
      .setContentTitle(title)
      .setContentText(body)
      .setContentIntent(openPending)
      .setAutoCancel(true)
      .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)

    if (includeRechargeAction) {
      val payIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_OPEN_RECHARGE, true)
        putExtra(MainActivity.EXTRA_RECHARGE_AC, rechargeAc)
      }
      val payPending = PendingIntent.getActivity(
        context,
        notifId + 100,
        payIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      builder.addAction(0, "去充值", payPending)
    }

    runCatching {
      NotificationManagerCompat.from(context).notify(notifId, builder.build())
    }
  }

  private fun canNotify(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }
}
