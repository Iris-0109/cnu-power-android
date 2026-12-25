package com.cnu.dormpower

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.cnu.dormpower.ui.HomeScreen
import com.cnu.dormpower.ui.PayWebViewScreen
import com.cnu.dormpower.ui.PowerViewModel
import com.cnu.dormpower.ui.RechargeSheet
import com.cnu.dormpower.ui.RoomPickerDialog
import com.cnu.dormpower.ui.SettingsScreen
import com.cnu.dormpower.ui.TunnelConfigDialog
import com.cnu.dormpower.ui.theme.DormPowerTheme

class MainActivity : ComponentActivity() {

  private val viewModel: PowerViewModel by viewModels()

  private val notificationPermissionLauncher = registerForActivityResult(
    ActivityResultContracts.RequestPermission(),
  ) { /* handled gracefully by PowerNotifier */ }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    requestNotificationPermissionIfNeeded()
    handleLaunchIntent(intent)

    setContent {
      val state by viewModel.uiState.collectAsStateWithLifecycle()

      DormPowerTheme(themeMode = state.settings.themeMode) {
        val activePay = state.paySession
        when {
          activePay != null -> {
            PayWebViewScreen(
              url = activePay.url,
              proxyAddress = activePay.proxyAddress,
              onClose = viewModel::closePayWebView,
              onLaunchPaymentApp = { viewModel.onLaunchedExternalPaymentApp() },
            )
          }

          state.showSettings -> {
            BackHandler { viewModel.closeSettings() }
            SettingsScreen(
              settings = state.settings,
              tunnelHasSavedNode = state.tunnelHasSavedNode,
              snackbarMessage = state.snackbarMessage,
              onConsumeSnackbar = viewModel::consumeSnackbar,
              onBack = viewModel::closeSettings,
              onOpenRoomPicker = viewModel::openRoomPicker,
              onOpenTunnelDialog = viewModel::openTunnelDialog,
              onAlertEnabledChange = viewModel::updateAlertEnabled,
              onAlertThresholdChange = viewModel::updateAlertThreshold,
              onDailyReportEnabledChange = viewModel::updateDailyReportEnabled,
              onDailyReportHourChange = viewModel::updateDailyReportHour,
              onThemeModeChange = viewModel::updateThemeMode,
              onSendTestNotification = {
                requestNotificationPermissionIfNeeded()
                viewModel.sendTestNotification()
              },
            )
          }

          else -> {
            HomeScreen(
              state = state,
              onRefresh = { viewModel.refresh(silent = false) },
              onOpenSettings = viewModel::openSettings,
              onSelectTab = viewModel::selectTab,
              onOpenRecharge = viewModel::openRecharge,
              onConsumeSnackbar = viewModel::consumeSnackbar,
            )
          }
        }

        if (state.showRechargeSheet) {
          RechargeSheet(
            room = state.settings.room,
            snapshot = state.snapshot,
            isAcSelected = state.rechargeAcSelected,
            isSubmitting = state.isCreatingOrder,
            onSelectMeter = viewModel::selectRechargeMeter,
            onDismiss = viewModel::dismissRecharge,
            onSubmit = viewModel::submitRecharge,
          )
        }

        if (state.showRoomPicker) {
          RoomPickerDialog(
            currentRoom = state.settings.room,
            entries = state.queryEntries,
            isLoading = state.isLoadingRooms,
            isResolving = state.isResolvingRoom,
            onDismiss = viewModel::dismissRoomPicker,
            onConfirm = viewModel::applyRoomSelection,
          )
        }

        if (state.showTunnelDialog) {
          TunnelConfigDialog(
            settings = state.settings,
            hasSavedNode = state.tunnelHasSavedNode,
            isTesting = state.isTestingTunnel,
            onDismiss = viewModel::dismissTunnelDialog,
            onSave = viewModel::saveTunnelConfig,
            onTest = viewModel::testTunnelConfig,
            onReset = viewModel::resetTunnelNode,
          )
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    handleLaunchIntent(intent)
  }

  override fun onResume() {
    super.onResume()
    viewModel.onAppResumed()
  }

  private fun handleLaunchIntent(intent: Intent?) {
    if (intent?.getBooleanExtra(EXTRA_OPEN_RECHARGE, false) == true) {
      val ac = intent.getBooleanExtra(EXTRA_RECHARGE_AC, false)
      viewModel.openRecharge(ac)
      intent.removeExtra(EXTRA_OPEN_RECHARGE)
    }
  }

  private fun requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        this,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  companion object {
    const val EXTRA_OPEN_RECHARGE = "open_recharge"
    const val EXTRA_RECHARGE_AC = "recharge_ac"
  }
}
