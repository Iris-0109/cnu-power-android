package com.cnu.dormpower.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cnu.dormpower.data.AppSettings
import com.cnu.dormpower.data.CnuPowerClient
import com.cnu.dormpower.data.DormSnapshot
import com.cnu.dormpower.data.PowerPrefs
import com.cnu.dormpower.data.QueryIdEntry
import com.cnu.dormpower.data.RoomConfig
import com.cnu.dormpower.data.ThemeMode
import com.cnu.dormpower.data.TsBridgeManager
import com.cnu.dormpower.widget.PowerWidgetProvider
import com.cnu.dormpower.worker.PowerCheckWorker
import com.cnu.dormpower.worker.PowerNotifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class UsageTab(val label: String) {
  LIGHTING("照明"),
  AC("空调"),
  BOTH("双表"),
}

data class PaySession(
  val url: String,
  val proxyAddress: String?,
)

data class PowerUiState(
  val settings: AppSettings = AppSettings(),
  val snapshot: DormSnapshot? = null,
  val usedTunnel: Boolean = false,
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val selectedTab: UsageTab = UsageTab.LIGHTING,
  val showRechargeSheet: Boolean = false,
  val rechargeAcSelected: Boolean = false,
  val isCreatingOrder: Boolean = false,
  val paySession: PaySession? = null,
  val showSettings: Boolean = false,
  val showRoomPicker: Boolean = false,
  val showTunnelDialog: Boolean = false,
  val isTestingTunnel: Boolean = false,
  val tunnelHasSavedNode: Boolean = false,
  val queryEntries: List<QueryIdEntry> = emptyList(),
  val isLoadingRooms: Boolean = false,
  val isResolvingRoom: Boolean = false,
  val snackbarMessage: String? = null,
)

class PowerViewModel(application: Application) : AndroidViewModel(application) {

  private val prefs = PowerPrefs(application)
  private var awaitingReturnRefresh = false

  private val _uiState = MutableStateFlow(
    PowerUiState(
      settings = prefs.loadSettings(),
      snapshot = prefs.loadSnapshot(),
      tunnelHasSavedNode = TsBridgeManager.hasSavedState(application),
    ),
  )
  val uiState: StateFlow<PowerUiState> = _uiState.asStateFlow()

  init {
    refresh(silent = false, forceLive = false)
  }

  fun refresh(silent: Boolean = false, forceLive: Boolean = true) {
    if (_uiState.value.isLoading) return
    val ctx = getApplication<Application>()
    val settings = _uiState.value.settings
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = if (silent) it.errorMessage else null) }
      runCatching { CnuPowerClient.fetchDormAuto(ctx, settings, forceLive = forceLive) }
        .onSuccess { res ->
          prefs.saveSnapshot(res.data)
          _uiState.update {
            it.copy(
              snapshot = res.data,
              usedTunnel = res.usedTunnel,
              tunnelHasSavedNode = TsBridgeManager.hasSavedState(ctx),
              isLoading = false,
              errorMessage = null,
            )
          }
          PowerWidgetProvider.updateAll(ctx)
          PowerNotifier.evaluateAndNotify(ctx, _uiState.value.settings, res.data, prefs)
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = err.message ?: "刷新失败",
            )
          }
        }
    }
  }

  fun onAppResumed() {
    if (awaitingReturnRefresh) {
      awaitingReturnRefresh = false
      refresh(silent = true)
    }
  }

  fun selectTab(tab: UsageTab) {
    _uiState.update { it.copy(selectedTab = tab) }
  }

  fun openRecharge(isAc: Boolean) {
    _uiState.update {
      it.copy(
        showRechargeSheet = true,
        rechargeAcSelected = isAc,
      )
    }
  }

  fun selectRechargeMeter(isAc: Boolean) {
    _uiState.update { it.copy(rechargeAcSelected = isAc) }
  }

  fun dismissRecharge() {
    _uiState.update { it.copy(showRechargeSheet = false, isCreatingOrder = false) }
  }

  fun submitRecharge(kwh: Int) {
    val state = _uiState.value
    if (state.isCreatingOrder) return
    val meter = if (state.rechargeAcSelected) state.snapshot?.ac else state.snapshot?.lighting
    val config = if (state.rechargeAcSelected) state.settings.room.ac else state.settings.room.lighting
    val payId = meter?.payId?.takeIf { it > 0 } ?: config.payId
    val ct = (meter?.ct ?: 1).coerceAtLeast(1)
    val writePower = kwh / ct
    if (payId <= 0) {
      _uiState.update { it.copy(snackbarMessage = "未绑定电表支付编号，请在设置中重选房间") }
      return
    }
    if (writePower <= 0) {
      _uiState.update { it.copy(snackbarMessage = "请输入有效购电度数") }
      return
    }

    val ctx = getApplication<Application>()
    viewModelScope.launch {
      _uiState.update { it.copy(isCreatingOrder = true) }
      runCatching { CnuPowerClient.createPayOrderAuto(ctx, state.settings, payId, writePower) }
        .onSuccess { res ->
          _uiState.update {
            it.copy(
              isCreatingOrder = false,
              showRechargeSheet = false,
              usedTunnel = res.usedTunnel,
              paySession = PaySession(
                url = CnuPowerClient.goPayUrl(res.data),
                proxyAddress = res.tunnelProxyAddress,
              ),
            )
          }
        }
        .onFailure { err ->
          _uiState.update {
            it.copy(
              isCreatingOrder = false,
              snackbarMessage = err.message ?: "创建支付订单失败",
            )
          }
        }
    }
  }

  fun onLaunchedExternalPaymentApp() {
    awaitingReturnRefresh = true
  }

  fun closePayWebView() {
    _uiState.update { it.copy(paySession = null) }
    refresh(silent = true)
  }

  fun consumeSnackbar() {
    _uiState.update { it.copy(snackbarMessage = null) }
  }

  fun openSettings() {
    val ctx = getApplication<Application>()
    _uiState.update {
      it.copy(
        showSettings = true,
        tunnelHasSavedNode = TsBridgeManager.hasSavedState(ctx),
      )
    }
  }

  fun closeSettings() {
    _uiState.update { it.copy(showSettings = false) }
  }

  fun openTunnelDialog() {
    _uiState.update { it.copy(showTunnelDialog = true) }
  }

  fun dismissTunnelDialog() {
    if (!_uiState.value.isTestingTunnel) {
      _uiState.update { it.copy(showTunnelDialog = false) }
    }
  }

  fun saveTunnelConfig(enabled: Boolean, authKey: String, upstream: String) {
    updateSettings {
      it.copy(
        tunnelEnabled = enabled,
        tunnelAuthKey = authKey.trim(),
        tunnelUpstream = upstream.trim().ifBlank { "100.72.213.55:18080" },
      )
    }
    _uiState.update { it.copy(showTunnelDialog = false, snackbarMessage = "内置通道配置已保存") }
  }

  fun testTunnelConfig(authKey: String, upstream: String) {
    val ctx = getApplication<Application>()
    val cleanUpstream = upstream.trim().ifBlank { "100.72.213.55:18080" }
    val testSettings = _uiState.value.settings.copy(
      tunnelEnabled = true,
      tunnelAuthKey = authKey.trim(),
      tunnelUpstream = cleanUpstream,
    )
    updateSettings { testSettings }
    viewModelScope.launch {
      _uiState.update { it.copy(isTestingTunnel = true) }
      runCatching {
        val tunnel = TsBridgeManager.ensureRunning(ctx, testSettings)
        val res = CnuPowerClient.fetchDormAuto(ctx, testSettings, forceLive = false)
        prefs.saveSnapshot(res.data)
        PowerWidgetProvider.updateAll(ctx)
        tunnel to res.data
      }.onSuccess { (tunnel, snap) ->
        _uiState.update {
          it.copy(
            isTestingTunnel = false,
            showTunnelDialog = false,
            snapshot = snap,
            usedTunnel = true,
            tunnelHasSavedNode = true,
            snackbarMessage = "通道已连通 (${tunnel.tailscaleIp})",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isTestingTunnel = false,
            snackbarMessage = err.message ?: "通道测试失败",
          )
        }
      }
    }
  }

  fun resetTunnelNode() {
    val ctx = getApplication<Application>()
    viewModelScope.launch {
      TsBridgeManager.resetState(ctx)
      updateSettings { it.copy(tunnelAuthKey = "") }
      _uiState.update {
        it.copy(
          tunnelHasSavedNode = false,
          usedTunnel = false,
          snackbarMessage = "已重置内置通道节点",
        )
      }
    }
  }

  fun updateAlertEnabled(enabled: Boolean) {
    updateSettings { it.copy(alertEnabled = enabled) }
  }

  fun updateAlertThreshold(threshold: Int) {
    updateSettings { it.copy(alertThreshold = threshold.coerceIn(1, 50)) }
  }

  fun updateDailyReportEnabled(enabled: Boolean) {
    updateSettings { it.copy(dailyReportEnabled = enabled) }
  }

  fun updateDailyReportHour(hour: Int) {
    updateSettings { it.copy(dailyReportHour = hour.coerceIn(0, 23)) }
  }

  fun updateThemeMode(mode: ThemeMode) {
    updateSettings { it.copy(themeMode = mode) }
  }

  fun sendTestNotification() {
    val ctx = getApplication<Application>()
    PowerNotifier.sendTestNotification(ctx, _uiState.value.settings, _uiState.value.snapshot)
    _uiState.update { it.copy(snackbarMessage = "已发送测试通知") }
  }

  fun openRoomPicker() {
    val ctx = getApplication<Application>()
    val settings = _uiState.value.settings
    _uiState.update { it.copy(showRoomPicker = true) }
    if (_uiState.value.queryEntries.isEmpty() && !_uiState.value.isLoadingRooms) {
      viewModelScope.launch {
        _uiState.update { it.copy(isLoadingRooms = true) }
        runCatching { CnuPowerClient.fetchAllQueryIdsAuto(ctx, settings) }
          .onSuccess { list ->
            _uiState.update { it.copy(queryEntries = list, isLoadingRooms = false) }
          }
          .onFailure { err ->
            _uiState.update {
              it.copy(
                isLoadingRooms = false,
                showRoomPicker = false,
                snackbarMessage = err.message ?: "房间列表加载失败",
              )
            }
          }
      }
    }
  }

  fun dismissRoomPicker() {
    _uiState.update { it.copy(showRoomPicker = false) }
  }

  fun applyRoomSelection(campus: String, building: String, floor: String, room: String) {
    val ctx = getApplication<Application>()
    val settings = _uiState.value.settings
    val entries = _uiState.value.queryEntries
    viewModelScope.launch {
      _uiState.update { it.copy(isResolvingRoom = true) }
      runCatching {
        CnuPowerClient.resolveRoomConfigAuto(ctx, settings, campus, building, floor, room, entries)
      }.onSuccess { resolved: RoomConfig ->
        updateSettings { it.copy(room = resolved) }
        _uiState.update {
          it.copy(
            isResolvingRoom = false,
            showRoomPicker = false,
            snackbarMessage = "已切换至 ${resolved.shortTitle}",
          )
        }
        refresh(silent = false)
      }.onFailure { err ->
        _uiState.update {
          it.copy(
            isResolvingRoom = false,
            snackbarMessage = err.message ?: "切换宿舍失败",
          )
        }
      }
    }
  }

  // Keep userspace tsbridge warm across Activity switches so re-opening is instant (~0.4s).
  // Android reaps the child automatically when the process is evicted.

  private fun updateSettings(transform: (AppSettings) -> AppSettings) {
    val updated = transform(_uiState.value.settings)
    prefs.saveSettings(updated)
    _uiState.update { it.copy(settings = updated) }
    val ctx = getApplication<Application>()
    PowerWidgetProvider.updateAll(ctx)
    PowerCheckWorker.ensureScheduled(ctx)
  }
}
