package com.cnu.dormpower.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.cnu.dormpower.MainActivity
import com.cnu.dormpower.R
import com.cnu.dormpower.data.MeterSnapshot
import com.cnu.dormpower.data.PowerPrefs
import com.cnu.dormpower.worker.PowerCheckWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PowerWidgetProvider : AppWidgetProvider() {

  override fun onUpdate(
    context: Context,
    appWidgetManager: AppWidgetManager,
    appWidgetIds: IntArray,
  ) {
    appWidgetIds.forEach { id ->
      updateSingle(context, appWidgetManager, id)
    }
    PowerCheckWorker.ensureScheduled(context)
  }

  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    if (intent.action == ACTION_REFRESH) {
      PowerCheckWorker.enqueueImmediate(context)
      updateAll(context)
    }
  }

  companion object {
    const val ACTION_REFRESH = "com.cnu.dormpower.ACTION_WIDGET_REFRESH"

    fun updateAll(context: Context) {
      val mgr = AppWidgetManager.getInstance(context)
      val cn = ComponentName(context, PowerWidgetProvider::class.java)
      val ids = mgr.getAppWidgetIds(cn)
      ids.forEach { id -> updateSingle(context, mgr, id) }
    }

    private fun updateSingle(
      context: Context,
      mgr: AppWidgetManager,
      appWidgetId: Int,
    ) {
      val prefs = PowerPrefs(context)
      val settings = prefs.loadSettings()
      val snapshot = prefs.loadSnapshot()
      val threshold = settings.alertThreshold

      val views = RemoteViews(context.packageName, R.layout.widget_power)
      views.setTextViewText(R.id.widget_room_title, settings.room.shortTitle)

      bindMeter(
        context = context,
        views = views,
        meter = snapshot?.lighting,
        fallbackLabel = settings.room.lighting.label,
        threshold = threshold,
        labelViewId = R.id.widget_lighting_label,
        valueViewId = R.id.widget_lighting_value,
        metaViewId = R.id.widget_lighting_meta,
      )

      bindMeter(
        context = context,
        views = views,
        meter = snapshot?.ac,
        fallbackLabel = settings.room.ac.label,
        threshold = threshold,
        labelViewId = R.id.widget_ac_label,
        valueViewId = R.id.widget_ac_value,
        metaViewId = R.id.widget_ac_meta,
      )

      val updatedText = if (snapshot != null && snapshot.updatedAtEpochMs > 0L) {
        val hm = SimpleDateFormat("HH:mm", Locale.US).format(Date(snapshot.updatedAtEpochMs))
        "更新 $hm"
      } else {
        "点刷新获取"
      }
      views.setTextViewText(R.id.widget_updated, updatedText)

      // Tap root -> open app
      val openIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
      val openPending = PendingIntent.getActivity(
        context,
        appWidgetId,
        openIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_root, openPending)

      // Tap refresh icon -> immediate background fetch
      val refreshIntent = Intent(context, PowerWidgetProvider::class.java).apply {
        action = ACTION_REFRESH
      }
      val refreshPending = PendingIntent.getBroadcast(
        context,
        appWidgetId + 2000,
        refreshIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPending)

      // Tap recharge pill -> open app directly to Recharge Sheet
      val payIntent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(MainActivity.EXTRA_OPEN_RECHARGE, true)
        val preferAc = (snapshot?.lighting?.remain ?: Double.MAX_VALUE) >
          (snapshot?.ac?.remain ?: Double.MAX_VALUE)
        putExtra(MainActivity.EXTRA_RECHARGE_AC, preferAc)
      }
      val payPending = PendingIntent.getActivity(
        context,
        appWidgetId + 3000,
        payIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      views.setOnClickPendingIntent(R.id.widget_btn_recharge, payPending)

      mgr.updateAppWidget(appWidgetId, views)
    }

    private fun bindMeter(
      context: Context,
      views: RemoteViews,
      meter: MeterSnapshot?,
      fallbackLabel: String,
      threshold: Int,
      labelViewId: Int,
      valueViewId: Int,
      metaViewId: Int,
    ) {
      views.setTextViewText(labelViewId, meter?.label ?: fallbackLabel)
      if (meter == null) {
        views.setTextViewText(valueViewId, "--")
        views.setTextColor(valueViewId, ContextCompat.getColor(context, R.color.widget_text_primary))
        views.setTextViewText(metaViewId, "等待更新")
        return
      }

      views.setTextViewText(valueViewId, "${meter.formattedRemain} 度")
      val colorRes = when {
        meter.remain <= threshold -> R.color.widget_danger
        meter.remain <= (threshold * 3).coerceAtLeast(15) -> R.color.widget_warn
        else -> R.color.widget_text_primary
      }
      views.setTextColor(valueViewId, ContextCompat.getColor(context, colorRes))

      val meta = meter.estimatedDays?.let { "约 $it 天" } ?: "余量充足"
      views.setTextViewText(metaViewId, meta)
    }
  }
}
