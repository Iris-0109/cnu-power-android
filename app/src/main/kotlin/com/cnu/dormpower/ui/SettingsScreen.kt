package com.cnu.dormpower.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cnu.dormpower.data.AppSettings
import com.cnu.dormpower.data.ThemeMode
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  settings: AppSettings,
  tunnelHasSavedNode: Boolean,
  snackbarMessage: String?,
  onConsumeSnackbar: () -> Unit,
  onBack: () -> Unit,
  onOpenRoomPicker: () -> Unit,
  onOpenTunnelDialog: () -> Unit,
  onAlertEnabledChange: (Boolean) -> Unit,
  onAlertThresholdChange: (Int) -> Unit,
  onDailyReportEnabledChange: (Boolean) -> Unit,
  onDailyReportHourChange: (Int) -> Unit,
  onThemeModeChange: (ThemeMode) -> Unit,
  onSendTestNotification: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(snackbarMessage) {
    if (!snackbarMessage.isNullOrBlank()) {
      snackbarHostState.showSnackbar(snackbarMessage)
      onConsumeSnackbar()
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = MaterialTheme.colorScheme.background,
        ),
        title = {
          Text(
            text = "设置",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Medium,
          )
        },
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = "返回",
            )
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .verticalScroll(rememberScrollState()),
    ) {
      val itemColors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background)

      // Room selection
      ListItem(
        colors = itemColors,
        modifier = Modifier.clickable(onClick = onOpenRoomPicker),
        leadingContent = { Icon(Icons.Rounded.Home, contentDescription = null) },
        headlineContent = { Text("宿舍房间") },
        supportingContent = { Text(settings.room.fullTitle) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
      )

      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
      )

      // Off-campus embedded userspace Tailscale channel
      val tunnelSubtitle = when {
        !settings.tunnelEnabled -> "已关闭"
        tunnelHasSavedNode -> "已绑定 · 自动接管校外访问"
        settings.tunnelAuthKey.isNotBlank() -> "已填密钥 · 待连接"
        else -> "未配置密钥"
      }
      ListItem(
        colors = itemColors,
        modifier = Modifier.clickable(onClick = onOpenTunnelDialog),
        leadingContent = { Icon(Icons.Rounded.VpnKey, contentDescription = null) },
        headlineContent = { Text("校外内置通道") },
        supportingContent = { Text(tunnelSubtitle) },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
      )

      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
      )

      // Low power alert
      ListItem(
        colors = itemColors,
        leadingContent = { Icon(Icons.Rounded.WarningAmber, contentDescription = null) },
        headlineContent = { Text("低电量预警") },
        supportingContent = { Text("剩余 ≤ ${settings.alertThreshold} 度时提醒") },
        trailingContent = {
          Switch(
            checked = settings.alertEnabled,
            onCheckedChange = onAlertEnabledChange,
          )
        },
      )

      if (settings.alertEnabled) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 24.dp, bottom = 12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "预警阈值",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "${settings.alertThreshold} 度",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = settings.alertThreshold.toFloat(),
            onValueChange = { onAlertThresholdChange(it.roundToInt()) },
            valueRange = 1f..30f,
            steps = 28,
          )
        }
      }

      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
      )

      // Daily report
      ListItem(
        colors = itemColors,
        leadingContent = { Icon(Icons.Rounded.Schedule, contentDescription = null) },
        headlineContent = { Text("每日速报") },
        supportingContent = { Text("每日 ${settings.dailyReportHour.toString().padStart(2, '0')}:00 后推送余量") },
        trailingContent = {
          Switch(
            checked = settings.dailyReportEnabled,
            onCheckedChange = onDailyReportEnabledChange,
          )
        },
      )

      if (settings.dailyReportEnabled) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(start = 56.dp, end = 24.dp, bottom = 12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "推送时段",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "${settings.dailyReportHour.toString().padStart(2, '0')}:00",
              style = MaterialTheme.typography.labelLarge,
              color = MaterialTheme.colorScheme.primary,
            )
          }
          Slider(
            value = settings.dailyReportHour.toFloat(),
            onValueChange = { onDailyReportHourChange(it.roundToInt()) },
            valueRange = 6f..22f,
            steps = 15,
          )
        }
      }

      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
      )

      // Test notification
      ListItem(
        colors = itemColors,
        modifier = Modifier.clickable(onClick = onSendTestNotification),
        leadingContent = { Icon(Icons.Rounded.NotificationsActive, contentDescription = null) },
        headlineContent = { Text("测试通知") },
        supportingContent = { Text("验证系统通知权限与样式") },
        trailingContent = { Icon(Icons.Rounded.ChevronRight, contentDescription = null) },
      )

      HorizontalDivider(
        modifier = Modifier.padding(horizontal = 16.dp),
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
      )

      // Appearance
      ListItem(
        colors = itemColors,
        leadingContent = { Icon(Icons.Rounded.DarkMode, contentDescription = null) },
        headlineContent = { Text("外观") },
      )
      val modes = listOf(
        ThemeMode.SYSTEM to "系统",
        ThemeMode.LIGHT to "浅色",
        ThemeMode.DARK to "深色",
      )
      SingleChoiceSegmentedButtonRow(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 56.dp, end = 24.dp, bottom = 16.dp),
      ) {
        modes.forEachIndexed { idx, (mode, label) ->
          SegmentedButton(
            selected = settings.themeMode == mode,
            onClick = { onThemeModeChange(mode) },
            shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
          ) {
            Text(label)
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 24.dp, vertical = 8.dp),
      ) {
        Text(
          text = "照明 ${settings.room.lighting.uid} · 空调 ${settings.room.ac.uid}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
fun TunnelConfigDialog(
  settings: AppSettings,
  hasSavedNode: Boolean,
  isTesting: Boolean,
  onDismiss: () -> Unit,
  onSave: (enabled: Boolean, authKey: String, upstream: String) -> Unit,
  onTest: (authKey: String, upstream: String) -> Unit,
  onReset: () -> Unit,
) {
  var enabled by remember(settings) { mutableStateOf(settings.tunnelEnabled) }
  var authKey by remember(settings) { mutableStateOf(settings.tunnelAuthKey) }
  var upstream by remember(settings) { mutableStateOf(settings.tunnelUpstream) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("校外内置通道") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("校外自动启用", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = enabled, onCheckedChange = { enabled = it })
        }

        OutlinedTextField(
          value = authKey,
          onValueChange = { authKey = it },
          label = { Text("Tailscale Auth Key") },
          placeholder = { Text(if (hasSavedNode) "已保存登录状态，可留空" else "tskey-auth-...") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
          value = upstream,
          onValueChange = { upstream = it },
          label = { Text("宿舍路由代理") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        if (hasSavedNode) {
          TextButton(
            enabled = !isTesting,
            onClick = onReset,
          ) {
            Text("重置已绑定节点", color = MaterialTheme.colorScheme.error)
          }
        }
      }
    },
    confirmButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(
          enabled = !isTesting && (authKey.isNotBlank() || hasSavedNode),
          onClick = { onTest(authKey, upstream) },
        ) {
          if (isTesting) {
            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          } else {
            Text("测试连通")
          }
        }
        TextButton(
          enabled = !isTesting,
          onClick = { onSave(enabled, authKey, upstream) },
        ) {
          Text("保存")
        }
      }
    },
    dismissButton = {
      TextButton(enabled = !isTesting, onClick = onDismiss) {
        Text("取消")
      }
    },
  )
}
