package com.cnu.dormpower.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.cnu.dormpower.data.DormSnapshot
import com.cnu.dormpower.data.RoomConfig

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RechargeSheet(
  room: RoomConfig,
  snapshot: DormSnapshot?,
  isAcSelected: Boolean,
  isSubmitting: Boolean,
  onSelectMeter: (Boolean) -> Unit,
  onDismiss: () -> Unit,
  onSubmit: (Int) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var kwhText by remember { mutableStateOf("40") }
  val presets = listOf(20, 40, 60, 100)

  val activeMeter = if (isAcSelected) snapshot?.ac else snapshot?.lighting
  val price = activeMeter?.price ?: 0.5003
  val ct = (activeMeter?.ct ?: 1).coerceAtLeast(1)
  val parsedKwh = kwhText.toIntOrNull()?.coerceAtLeast(0) ?: 0
  val effectiveKwh = (parsedKwh / ct) * ct
  val totalMoney = effectiveKwh * price

  ModalBottomSheet(
    onDismissRequest = { if (!isSubmitting) onDismiss() },
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 24.dp)
        .padding(bottom = 24.dp)
        .navigationBarsPadding(),
    ) {
      Text(
        text = "快捷购电",
        style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Medium,
      )
      Text(
        text = room.fullTitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(modifier = Modifier.height(16.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        val lightingRemain = snapshot?.lighting?.formattedRemain ?: "--"
        val acRemain = snapshot?.ac?.formattedRemain ?: "--"
        FilterChip(
          selected = !isAcSelected,
          onClick = { onSelectMeter(false) },
          label = { Text("照明 · ${lightingRemain}度") },
          modifier = Modifier.weight(1f),
        )
        FilterChip(
          selected = isAcSelected,
          onClick = { onSelectMeter(true) },
          label = { Text("空调 · ${acRemain}度") },
          modifier = Modifier.weight(1f),
        )
      }

      Spacer(modifier = Modifier.height(12.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        presets.forEach { preset ->
          FilterChip(
            selected = parsedKwh == preset,
            onClick = { kwhText = preset.toString() },
            label = { Text("${preset}度") },
            modifier = Modifier.weight(1f),
          )
        }
      }

      Spacer(modifier = Modifier.height(12.dp))

      OutlinedTextField(
        value = kwhText,
        onValueChange = { input ->
          kwhText = input.filter { it.isDigit() }.take(4)
        },
        label = { Text("购电量") },
        suffix = { Text("度") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
      )

      Spacer(modifier = Modifier.height(16.dp))

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
      ) {
        Text(
          text = "应付金额",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = "¥%.2f".format(totalMoney),
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      Spacer(modifier = Modifier.height(18.dp))

      Button(
        onClick = { onSubmit(effectiveKwh) },
        enabled = !isSubmitting && effectiveKwh > 0,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(50.dp),
      ) {
        if (isSubmitting) {
          CircularProgressIndicator(
            modifier = Modifier.size(20.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
        } else {
          Text(text = "前往校园支付", style = MaterialTheme.typography.titleSmall)
        }
      }
    }
  }
}
