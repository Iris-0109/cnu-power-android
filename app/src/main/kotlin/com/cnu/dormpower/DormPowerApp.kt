package com.cnu.dormpower

import android.app.Application
import com.cnu.dormpower.data.CnuPowerClient
import com.cnu.dormpower.data.PowerPrefs
import com.cnu.dormpower.data.TsBridgeManager
import com.cnu.dormpower.worker.PowerCheckWorker
import com.cnu.dormpower.worker.PowerNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DormPowerApp : Application() {
  private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onCreate() {
    super.onCreate()
    PowerNotifier.ensureChannels(this)
    PowerCheckWorker.ensureScheduled(this)

    // Pre-warm embedded tsnet tunnel immediately when launching on 5G cellular
    val settings = PowerPrefs(this).loadSettings()
    if (CnuPowerClient.isCellularOnly(this) && TsBridgeManager.isConfigured(this, settings)) {
      appScope.launch {
        runCatching { TsBridgeManager.ensureRunning(this@DormPowerApp, settings) }
      }
    }
  }
}
