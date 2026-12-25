package com.cnu.dormpower.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cnu.dormpower.data.CnuPowerClient
import com.cnu.dormpower.data.PowerPrefs
import com.cnu.dormpower.data.TsBridgeManager
import com.cnu.dormpower.widget.PowerWidgetProvider
import java.util.concurrent.TimeUnit

class PowerCheckWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val prefs = PowerPrefs(applicationContext)
    val settings = prefs.loadSettings()
    var usedTunnel = false

    return try {
      val res = CnuPowerClient.fetchDormAuto(applicationContext, settings)
      usedTunnel = res.usedTunnel
      prefs.saveSnapshot(res.data)
      PowerWidgetProvider.updateAll(applicationContext)
      PowerNotifier.evaluateAndNotify(applicationContext, settings, res.data, prefs)
      Result.success()
    } catch (_: Throwable) {
      Result.retry()
    } finally {
      if (usedTunnel) {
        // Release userspace tunnel after background check so zero RAM is held idle
        runCatching { TsBridgeManager.stop() }
      }
    }
  }

  companion object {
    private const val UNIQUE_PERIODIC = "dorm_power_periodic_check"
    private const val UNIQUE_IMMEDIATE = "dorm_power_immediate_check"

    fun ensureScheduled(context: Context) {
      val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

      val request = PeriodicWorkRequestBuilder<PowerCheckWorker>(4, TimeUnit.HOURS)
        .setConstraints(constraints)
        .build()

      WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
        UNIQUE_PERIODIC,
        ExistingPeriodicWorkPolicy.KEEP,
        request,
      )
    }

    fun enqueueImmediate(context: Context) {
      val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

      val request = OneTimeWorkRequestBuilder<PowerCheckWorker>()
        .setConstraints(constraints)
        .build()

      WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
        UNIQUE_IMMEDIATE,
        ExistingWorkPolicy.REPLACE,
        request,
      )
    }
  }
}
