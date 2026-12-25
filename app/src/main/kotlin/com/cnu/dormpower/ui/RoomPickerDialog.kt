package com.cnu.dormpower.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cnu.dormpower.data.QueryIdEntry
import com.cnu.dormpower.data.RoomConfig

@Composable
fun RoomPickerDialog(
  currentRoom: RoomConfig,
  entries: List<QueryIdEntry>,
  isLoading: Boolean,
  isResolving: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (campus: String, building: String, floor: String, room: String) -> Unit,
) {
  val campuses = remember(entries) { entries.map { it.campus }.distinct() }
  var selectedCampus by remember(entries) {
    mutableStateOf(
      campuses.firstOrNull { it == currentRoom.campus } ?: campuses.firstOrNull().orEmpty(),
    )
  }

  val buildings = remember(entries, selectedCampus) {
    entries.filter { it.campus == selectedCampus }.map { it.building }.distinct().sorted()
  }
  var selectedBuilding by remember(buildings) {
    mutableStateOf(
      buildings.firstOrNull { it == currentRoom.building } ?: buildings.firstOrNull().orEmpty(),
    )
  }

  val floors = remember(entries, selectedCampus, selectedBuilding) {
    entries
      .filter { it.campus == selectedCampus && it.building == selectedBuilding }
      .map { it.floor }
      .distinct()
      .sortedWith(compareBy({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
  }
  var selectedFloor by remember(floors) {
    mutableStateOf(
      floors.firstOrNull { it == currentRoom.floor } ?: floors.firstOrNull().orEmpty(),
    )
  }

  val rooms = remember(entries, selectedCampus, selectedBuilding, selectedFloor) {
    entries
      .filter {
        it.campus == selectedCampus && it.building == selectedBuilding && it.floor == selectedFloor
      }
      .map { it.room }
      .distinct()
      .sorted()
  }
  var selectedRoom by remember(rooms) {
    mutableStateOf(
      rooms.firstOrNull { it == currentRoom.room } ?: rooms.firstOrNull().orEmpty(),
    )
  }

  LaunchedEffect(buildings) {
    if (selectedBuilding !in buildings) selectedBuilding = buildings.firstOrNull().orEmpty()
  }
  LaunchedEffect(floors) {
    if (selectedFloor !in floors) selectedFloor = floors.firstOrNull().orEmpty()
  }
  LaunchedEffect(rooms) {
    if (selectedRoom !in rooms) selectedRoom = rooms.firstOrNull().orEmpty()
  }

  AlertDialog(
    onDismissRequest = { if (!isResolving) onDismiss() },
    title = { Text("选择宿舍") },
    text = {
      if (isLoading) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator()
        }
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          DropdownField("校区", selectedCampus, campuses) { selectedCampus = it }
          DropdownField("楼宇", selectedBuilding, buildings) { selectedBuilding = it }
          DropdownField("楼层", selectedFloor, floors) { selectedFloor = it }
          DropdownField("房间", selectedRoom, rooms) { selectedRoom = it }
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = !isLoading && !isResolving && selectedRoom.isNotBlank(),
        onClick = { onConfirm(selectedCampus, selectedBuilding, selectedFloor, selectedRoom) },
      ) {
        if (isResolving) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        } else {
          Text("确定")
        }
      }
    },
    dismissButton = {
      TextButton(enabled = !isResolving, onClick = onDismiss) {
        Text("取消")
      }
    },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DropdownField(
  label: String,
  value: String,
  options: List<String>,
  onSelect: (String) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }

  ExposedDropdownMenuBox(
    expanded = expanded,
    onExpandedChange = { expanded = !expanded },
  ) {
    OutlinedTextField(
      value = value,
      onValueChange = {},
      readOnly = true,
      singleLine = true,
      label = { Text(label) },
      trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
      modifier = Modifier
        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
        .fillMaxWidth(),
    )
    ExposedDropdownMenu(
      expanded = expanded,
      onDismissRequest = { expanded = false },
    ) {
      options.forEach { option ->
        DropdownMenuItem(
          text = { Text(option) },
          onClick = {
            onSelect(option)
            expanded = false
          },
        )
      }
    }
  }
}
