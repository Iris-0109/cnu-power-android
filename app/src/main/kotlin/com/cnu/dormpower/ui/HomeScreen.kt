package com.cnu.dormpower.ui

import android.content.res.Configuration
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.cnu.dormpower.data.AppSettings
import com.cnu.dormpower.data.DailyUsage
import com.cnu.dormpower.data.DormSnapshot
import com.cnu.dormpower.data.MeterSnapshot
import com.cnu.dormpower.data.PurchaseRecord
import com.cnu.dormpower.data.ThemeMode
import com.cnu.dormpower.ui.theme.DormPowerTheme
import com.cnu.dormpower.ui.theme.StatusColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
  state: PowerUiState,
  onRefresh: () -> Unit,
  onOpenSettings: () -> Unit,
  onSelectTab: (UsageTab) -> Unit,
  onOpenRecharge: (Boolean) -> Unit,
  onConsumeSnackbar: () -> Unit,
) {
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.snackbarMessage) {
    val msg = state.snackbarMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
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
          Column {
            Text(
              text = "宿舍电量",
              style = MaterialTheme.typography.titleLarge,
              fontWeight = FontWeight.Medium,
            )
            Text(
              text = if (state.usedTunnel) "${state.settings.room.fullTitle} · 内置通道" else state.settings.room.fullTitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        },
        actions = {
          IconButton(onClick = onRefresh, enabled = !state.isLoading) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = "刷新",
            )
          }
          IconButton(onClick = onOpenSettings) {
            Icon(
              imageVector = Icons.Rounded.Settings,
              contentDescription = "设置",
            )
          }
        },
      )
    },
  ) { innerPadding ->
    PullToRefreshBox(
      isRefreshing = state.isLoading,
      onRefresh = onRefresh,
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (!state.errorMessage.isNullOrBlank()) {
          item(key = "error") {
            Surface(
              shape = RoundedCornerShape(16.dp),
              color = MaterialTheme.colorScheme.errorContainer,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(
                text = state.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
              )
            }
          }
        }

        // Dual meter hero cards
        item(key = "meters") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            MeterHeroCard(
              title = state.settings.room.lighting.label,
              icon = Icons.Rounded.Lightbulb,
              meter = state.snapshot?.lighting,
              alertThreshold = state.settings.alertThreshold,
              onRecharge = { onOpenRecharge(false) },
              modifier = Modifier.weight(1f),
            )
            MeterHeroCard(
              title = state.settings.room.ac.label,
              icon = Icons.Rounded.AcUnit,
              meter = state.snapshot?.ac,
              alertThreshold = state.settings.alertThreshold,
              onRecharge = { onOpenRecharge(true) },
              modifier = Modifier.weight(1f),
            )
          }
        }

        // 30-day usage chart
        item(key = "chart") {
          UsageChartCard(
            lighting = state.snapshot?.lighting,
            ac = state.snapshot?.ac,
            selectedTab = state.selectedTab,
            onSelectTab = onSelectTab,
          )
        }

        // Recent purchases
        item(key = "purchases") {
          val purchaseMeter = when (state.selectedTab) {
            UsageTab.AC -> state.snapshot?.ac
            else -> state.snapshot?.lighting ?: state.snapshot?.ac
          }
          val meterTag = when (state.selectedTab) {
            UsageTab.AC -> state.settings.room.ac.label
            else -> state.settings.room.lighting.label
          }
          RecentPurchasesCard(
            meterLabel = meterTag,
            records = purchaseMeter?.purchases.orEmpty(),
          )
        }

        // Subtle single-line reading cutoff footer
        item(key = "footer") {
          val cutoff = state.snapshot?.readingTime.orEmpty()
          if (cutoff.isNotBlank()) {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = "抄表截至 $cutoff",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
          Spacer(modifier = Modifier.height(12.dp))
        }
      }
    }
  }
}

@Composable
private fun MeterHeroCard(
  title: String,
  icon: ImageVector,
  meter: MeterSnapshot?,
  alertThreshold: Int,
  onRecharge: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val dark = isSystemInDarkTheme()
  val isLow = meter != null && meter.remain <= alertThreshold
  val isWarn = meter != null && !isLow && meter.remain <= (alertThreshold * 3).coerceAtLeast(15)

  val containerColor = when {
    isLow -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
    else -> MaterialTheme.colorScheme.surfaceContainerLow
  }

  val valueColor = when {
    isLow -> MaterialTheme.colorScheme.error
    isWarn -> if (dark) StatusColors.WarningDark else StatusColors.WarningLight
    else -> MaterialTheme.colorScheme.onSurface
  }

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(24.dp),
    color = containerColor,
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
          )
        }

        val statusBadge = when {
          isLow -> "低电量"
          meter != null && meter.payStatus != 1 -> meter.payStatusText
          else -> null
        }
        if (statusBadge != null) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = if (isLow) {
              MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
            } else {
              MaterialTheme.colorScheme.primaryContainer
            },
          ) {
            Text(
              text = statusBadge,
              style = MaterialTheme.typography.labelSmall,
              color = if (isLow) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
              maxLines = 1,
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      Row(verticalAlignment = Alignment.Bottom) {
        Text(
          text = meter?.formattedRemain ?: "--",
          style = MaterialTheme.typography.displaySmall,
          fontWeight = FontWeight.SemiBold,
          color = valueColor,
          maxLines = 1,
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = "度",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(bottom = 6.dp),
        )
      }

      Spacer(modifier = Modifier.height(6.dp))

      val meta = if (meter == null) {
        "等待更新"
      } else {
        val daysText = meter.estimatedDays?.let { "约 ${it} 天" } ?: "余量充足"
        val rate = if (meter.avg7Days > 0.05) meter.avg7Days else meter.avg30Days
        if (rate > 0.05) "$daysText · 日均 ${"%.1f".format(rate)}" else daysText
      }
      Text(
        text = meta,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )

      Spacer(modifier = Modifier.height(14.dp))

      FilledTonalButton(
        onClick = onRecharge,
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(38.dp),
      ) {
        Icon(
          imageVector = Icons.Rounded.Bolt,
          contentDescription = null,
          modifier = Modifier.size(16.dp),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
          text = "充值",
          style = MaterialTheme.typography.labelLarge,
        )
      }
    }
  }
}

@Composable
private fun RecentPurchasesCard(
  meterLabel: String,
  records: List<PurchaseRecord>,
) {
  Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "最近购电",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Medium,
        )
        Text(
          text = meterLabel,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      if (records.isEmpty()) {
        Text(
          text = "暂无记录",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        records.forEachIndexed { idx, rec ->
          if (idx > 0) {
            HorizontalDivider(
              modifier = Modifier.padding(vertical = 10.dp),
              color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
            )
          }
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = rec.time,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = "+${rec.kwh} 度",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
              )
              Spacer(modifier = Modifier.width(12.dp))
              Text(
                text = rec.amount,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }
}

private fun samplePreviewState(): PowerUiState {
  val lightingUsages = listOf(
    4.25, 6.47, 5.06, 4.83, 2.59, 3.66, 4.40, 4.08, 4.48, 3.87,
    4.09, 2.70, 4.70, 4.79, 3.61, 5.72, 4.06, 5.06, 3.40, 3.40,
    4.39, 4.92, 5.03, 4.20, 3.51, 2.85, 3.21, 3.91, 3.86, null,
  ).mapIndexed { i, v -> DailyUsage("2026-11-${(i + 1).toString().padStart(2, '0')}", v) }

  val acUsages = listOf(
    3.44, 4.09, 5.24, 0.01, 2.85, 2.23, 3.12, 3.10, 4.21, 3.90,
    2.49, 2.69, 2.60, 3.68, 3.10, 3.49, 3.97, 4.14, 2.92, 2.81,
    4.02, 2.60, 4.14, 4.03, 2.21, 2.80, 2.44, 3.39, 3.48, null,
  ).mapIndexed { i, v -> DailyUsage("2026-11-${(i + 1).toString().padStart(2, '0')}", v) }

  return PowerUiState(
    settings = AppSettings(),
    snapshot = DormSnapshot(
      lighting = MeterSnapshot(
        label = "照明",
        uid = "100202011821",
        payId = 1186,
        remain = 11.0,
        readingTime = "12/13 00:00",
        dailyUsages = lightingUsages,
        purchases = listOf(
          PurchaseRecord("11/16 17:05", "120", "¥60.04"),
          PurchaseRecord("10/22 22:05", "120", "¥60.04"),
          PurchaseRecord("09/25 19:55", "120", "¥60.04"),
        ),
      ),
      ac = MeterSnapshot(
        label = "空调",
        uid = "100208010937",
        payId = 2869,
        remain = 29.0,
        readingTime = "12/13 00:00",
        dailyUsages = acUsages,
        purchases = listOf(
          PurchaseRecord("12/09 15:30", "40", "¥20.01"),
          PurchaseRecord("11/21 12:10", "60", "¥30.02"),
        ),
      ),
    ),
  )
}

@Preview(name = "Home Light", showBackground = true, widthDp = 412, heightDp = 915)
@Composable
fun HomeScreenLightPreview() {
  DormPowerTheme(themeMode = ThemeMode.LIGHT) {
    HomeScreen(
      state = samplePreviewState(),
      onRefresh = {},
      onOpenSettings = {},
      onSelectTab = {},
      onOpenRecharge = {},
      onConsumeSnackbar = {},
    )
  }
}

@Preview(
  name = "Home Dark",
  showBackground = true,
  widthDp = 412,
  heightDp = 915,
  uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
fun HomeScreenDarkPreview() {
  DormPowerTheme(themeMode = ThemeMode.DARK) {
    HomeScreen(
      state = samplePreviewState(),
      onRefresh = {},
      onOpenSettings = {},
      onSelectTab = {},
      onOpenRecharge = {},
      onConsumeSnackbar = {},
    )
  }
}
