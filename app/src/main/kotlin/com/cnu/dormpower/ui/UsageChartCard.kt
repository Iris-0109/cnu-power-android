package com.cnu.dormpower.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.cnu.dormpower.data.DailyUsage
import com.cnu.dormpower.data.MeterSnapshot
import com.cnu.dormpower.ui.theme.StatusColors
import kotlin.math.roundToInt

@Composable
fun UsageChartCard(
  lighting: MeterSnapshot?,
  ac: MeterSnapshot?,
  selectedTab: UsageTab,
  onSelectTab: (UsageTab) -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedIndex by remember(selectedTab) { mutableStateOf<Int?>(null) }

  val primaryColor = MaterialTheme.colorScheme.primary
  val acColor = if (isSystemInDarkTheme()) StatusColors.AcChartDark else StatusColors.AcChartLight
  val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

  val primarySeries: List<DailyUsage> = when (selectedTab) {
    UsageTab.LIGHTING -> lighting?.dailyUsages.orEmpty()
    UsageTab.AC -> ac?.dailyUsages.orEmpty()
    UsageTab.BOTH -> lighting?.dailyUsages.orEmpty().ifEmpty { ac?.dailyUsages.orEmpty() }
  }
  val secondarySeries: List<DailyUsage> = if (selectedTab == UsageTab.BOTH) {
    ac?.dailyUsages.orEmpty()
  } else {
    emptyList()
  }

  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(modifier = Modifier.padding(20.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = "30天用电",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Medium,
        )

        SingleChoiceSegmentedButtonRow {
          UsageTab.entries.forEachIndexed { idx, tab ->
            SegmentedButton(
              selected = selectedTab == tab,
              onClick = { onSelectTab(tab) },
              shape = SegmentedButtonDefaults.itemShape(index = idx, count = UsageTab.entries.size),
              icon = {},
            ) {
              Text(
                text = tab.label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
              )
            }
          }
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      // Selected day readout or subtle dual-line legend
      val activeIdx = selectedIndex?.takeIf { it in primarySeries.indices }
      if (activeIdx != null) {
        val dateLabel = primarySeries[activeIdx].date.takeLast(5).replace('-', '/')
        val readout = when (selectedTab) {
          UsageTab.LIGHTING -> "$dateLabel · ${formatKwh(primarySeries[activeIdx].kwh)}"
          UsageTab.AC -> "$dateLabel · ${formatKwh(primarySeries[activeIdx].kwh)}"
          UsageTab.BOTH -> {
            val lVal = formatKwh(primarySeries.getOrNull(activeIdx)?.kwh)
            val aVal = formatKwh(secondarySeries.getOrNull(activeIdx)?.kwh)
            "$dateLabel · 照明 $lVal · 空调 $aVal"
          }
        }
        Text(
          text = readout,
          style = MaterialTheme.typography.labelMedium,
          color = primaryColor,
        )
      } else if (selectedTab == UsageTab.BOTH) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          LegendDot(color = primaryColor, label = "照明")
          LegendDot(color = acColor, label = "空调")
        }
      } else {
        Spacer(modifier = Modifier.height(16.dp))
      }

      Spacer(modifier = Modifier.height(10.dp))

      if (primarySeries.isEmpty()) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(140.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = "暂无用电数据",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      } else {
        val allValues = buildList {
          primarySeries.forEach { it.kwh?.let(::add) }
          secondarySeries.forEach { it.kwh?.let(::add) }
        }
        val maxVal = (allValues.maxOrNull() ?: 1.0).coerceAtLeast(1.0)

        Canvas(
          modifier = Modifier
            .fillMaxWidth()
            .height(148.dp)
            .pointerInput(primarySeries) {
              detectTapGestures { offset ->
                if (primarySeries.isNotEmpty()) {
                  val step = size.width.toFloat() / primarySeries.size
                  val idx = (offset.x / step).toInt().coerceIn(0, primarySeries.lastIndex)
                  selectedIndex = if (selectedIndex == idx) null else idx
                }
              }
            },
        ) {
          val w = size.width
          val h = size.height
          val topPad = 8.dp.toPx()
          val bottomPad = 6.dp.toPx()
          val plotH = h - topPad - bottomPad

          // Subtle horizontal guide lines
          for (i in 0..2) {
            val y = topPad + plotH * (i / 2f)
            drawLine(
              color = gridColor,
              start = Offset(0f, y),
              end = Offset(w, y),
              strokeWidth = 1.dp.toPx(),
            )
          }

          val count = primarySeries.size
          val step = w / count.coerceAtLeast(1)

          if (selectedTab != UsageTab.BOTH) {
            val barColor = if (selectedTab == UsageTab.AC) acColor else primaryColor
            val barWidth = (step * 0.58f).coerceAtLeast(2.dp.toPx())
            primarySeries.forEachIndexed { idx, item ->
              val v = item.kwh ?: return@forEachIndexed
              val ratio = (v / maxVal).toFloat().coerceIn(0f, 1f)
              val barH = (plotH * ratio).coerceAtLeast(2.dp.toPx())
              val left = idx * step + (step - barWidth) / 2f
              val top = topPad + plotH - barH
              val alpha = if (selectedIndex == null || selectedIndex == idx) 1f else 0.35f
              drawRoundRect(
                color = barColor.copy(alpha = alpha),
                topLeft = Offset(left, top),
                size = Size(barWidth, barH),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
              )
            }
          } else {
            fun drawLineSeries(series: List<DailyUsage>, color: Color) {
              val path = Path()
              var started = false
              series.forEachIndexed { idx, item ->
                val v = item.kwh
                if (v == null) {
                  started = false
                  return@forEachIndexed
                }
                val x = idx * step + step / 2f
                val y = topPad + plotH * (1f - (v / maxVal).toFloat().coerceIn(0f, 1f))
                if (!started) {
                  path.moveTo(x, y)
                  started = true
                } else {
                  path.lineTo(x, y)
                }
              }
              drawPath(
                path = path,
                color = color,
                style = Stroke(
                  width = 2.5.dp.toPx(),
                  cap = StrokeCap.Round,
                  join = StrokeJoin.Round,
                ),
              )
            }

            drawLineSeries(primarySeries, primaryColor)
            drawLineSeries(secondarySeries, acColor)

            selectedIndex?.takeIf { it in primarySeries.indices }?.let { idx ->
              val x = idx * step + step / 2f
              drawLine(
                color = gridColor.copy(alpha = 0.9f),
                start = Offset(x, topPad),
                end = Offset(x, topPad + plotH),
                strokeWidth = 1.dp.toPx(),
              )
              primarySeries.getOrNull(idx)?.kwh?.let { v ->
                val y = topPad + plotH * (1f - (v / maxVal).toFloat().coerceIn(0f, 1f))
                drawCircle(color = primaryColor, radius = 4.dp.toPx(), center = Offset(x, y))
              }
              secondarySeries.getOrNull(idx)?.kwh?.let { v ->
                val y = topPad + plotH * (1f - (v / maxVal).toFloat().coerceIn(0f, 1f))
                drawCircle(color = acColor, radius = 4.dp.toPx(), center = Offset(x, y))
              }
            }
          }
        }

        // Minimal x-axis date ticks (start / mid / end)
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          val first = primarySeries.first().date.takeLast(5).replace('-', '/')
          val mid = primarySeries[primarySeries.size / 2].date.takeLast(5).replace('-', '/')
          val last = primarySeries.last().date.takeLast(5).replace('-', '/')
          AxisLabel(first)
          AxisLabel(mid)
          AxisLabel(last)
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Concise 3-metric footer
        val (avg, max, total) = when (selectedTab) {
          UsageTab.LIGHTING -> Triple(
            lighting?.avg30Days ?: 0.0,
            lighting?.max30Days ?: 0.0,
            lighting?.total30Days ?: 0.0,
          )
          UsageTab.AC -> Triple(
            ac?.avg30Days ?: 0.0,
            ac?.max30Days ?: 0.0,
            ac?.total30Days ?: 0.0,
          )
          UsageTab.BOTH -> {
            val combined = primarySeries.indices.mapNotNull { i ->
              val a = primarySeries.getOrNull(i)?.kwh
              val b = secondarySeries.getOrNull(i)?.kwh
              if (a == null && b == null) null else (a ?: 0.0) + (b ?: 0.0)
            }
            Triple(
              if (combined.isEmpty()) 0.0 else combined.average(),
              combined.maxOrNull() ?: 0.0,
              combined.sum(),
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          StatItem(label = "日均", value = "%.1f 度".format(avg))
          StatItem(label = "峰值", value = "%.1f 度".format(max))
          StatItem(label = "30天合计", value = "${total.roundToInt()} 度")
        }
      }
    }
  }
}

@Composable
private fun LegendDot(color: Color, label: String) {
  Row(verticalAlignment = Alignment.CenterVertically) {
    Box(
      modifier = Modifier
        .size(8.dp)
        .background(color, CircleShape),
    )
    Spacer(modifier = Modifier.width(6.dp))
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun AxisLabel(text: String) {
  Text(
    text = text,
    style = MaterialTheme.typography.labelSmall,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
  )
}

@Composable
private fun StatItem(label: String, value: String) {
  Column {
    Text(
      text = label,
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(modifier = Modifier.height(2.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.titleSmall,
      fontWeight = FontWeight.Medium,
    )
  }
}

private fun formatKwh(kwh: Double?): String = if (kwh == null) "--" else "%.2f 度".format(kwh)
