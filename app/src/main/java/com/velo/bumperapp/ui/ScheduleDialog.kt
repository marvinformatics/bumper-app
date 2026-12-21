package com.velo.bumperapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Schedule
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/** Adds or edits one schedule; every change goes to the robot only when saved. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleDialog(schedule: Schedule, state: UiState, session: Session, onDismiss: () -> Unit) {
  var draft by remember(schedule) { mutableStateOf(schedule) }
  var pickingTime by remember { mutableStateOf(false) }
  var deleting by remember { mutableStateOf(false) }
  val known = schedule.wholeHouse || schedule.type == Schedule.ROOMS
  val rooms = state.map?.map?.rooms.orEmpty()
  LaunchedEffect(draft.type) { if (draft.type == Schedule.ROOMS) session.loadMap() }

  AlertDialog(
      onDismissRequest = onDismiss,
      title = {
        Text(
            stringResource(
                if (schedule.sid.isEmpty()) R.string.schedule_new else R.string.schedule_edit
            )
        )
      },
      text = {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.schedule_on), Modifier.weight(1f))
            Switch(checked = draft.enabled, onCheckedChange = { draft = draft.copy(enabled = it) })
          }
          TextButton(onClick = { pickingTime = true }) {
            Text("${stringResource(R.string.schedule_time)} ${draft.time}")
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WEEK.forEachIndexed { index, day ->
              val on = draft.repeat.getOrNull(index) == '1'
              FilterChip(
                  selected = on,
                  onClick = { draft = draft.withDay(index, !on) },
                  label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
              )
            }
          }
          Text(stringResource(R.string.schedule_what), style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = draft.wholeHouse,
                onClick = { draft = draft.cleaningWholeHouse() },
                label = { Text(stringResource(R.string.clean_type_auto)) },
            )
            FilterChip(
                selected = draft.type == Schedule.ROOMS,
                onClick = { draft = draft.cleaningRooms(draft.rooms) },
                label = { Text(stringResource(R.string.clean_type_rooms)) },
            )
          }
          if (!known && draft.type == schedule.type) {
            Text(stringResource(R.string.schedule_other_type, draft.type))
          }
          if (draft.type == Schedule.ROOMS) {
            if (rooms.isEmpty()) Text(stringResource(R.string.map_loading))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              rooms.forEach { room ->
                val picked = room.mssid in draft.rooms
                FilterChip(
                    selected = picked,
                    onClick = {
                      draft =
                          draft.cleaningRooms(
                              if (picked) draft.rooms - room.mssid else draft.rooms + room.mssid
                          )
                    },
                    label = {
                      Text(
                          state.roomNames[room.mssid]
                              ?: stringResource(R.string.map_room_default, room.mssid)
                      )
                    },
                )
              }
            }
          }
          if (schedule.sid.isNotEmpty()) {
            TextButton(onClick = { deleting = true }) {
              Text(stringResource(R.string.schedule_delete))
            }
          }
        }
      },
      confirmButton = {
        TextButton(
            enabled = draft.ready && (schedule.sid.isEmpty() || draft != schedule),
            onClick = {
              session.saveSchedule(draft)
              onDismiss()
            },
        ) {
          Text(stringResource(R.string.schedule_save))
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )

  if (pickingTime) {
    TimeDialog(
        draft.time,
        onDismiss = { pickingTime = false },
        onConfirm = {
          draft = draft.copy(time = it)
          pickingTime = false
        },
    )
  }

  if (deleting) {
    AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(R.string.schedule_delete_title)) },
        text = { Text(stringResource(R.string.schedule_delete_detail)) },
        confirmButton = {
          TextButton(
              onClick = {
                session.deleteSchedule(schedule.sid)
                deleting = false
                onDismiss()
              }
          ) {
            Text(stringResource(R.string.schedule_delete))
          }
        },
        dismissButton = {
          TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

internal val WEEK = listOf(DayOfWeek.SUNDAY) + DayOfWeek.entries.filter { it != DayOfWeek.SUNDAY }
