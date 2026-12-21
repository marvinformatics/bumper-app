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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Schedule
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * Adds or edits one schedule; every change goes to the robot only when saved, and the dialog stays
 * open until the robot takes it. Rooms can be picked only on the map the schedule belongs to; a
 * stored schedule that names no map counts as another map's.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleDialog(schedule: Schedule, state: UiState, session: Session, onDismiss: () -> Unit) {
  var draft by remember(schedule) { mutableStateOf(schedule) }
  var pickingTime by remember { mutableStateOf(false) }
  var deleting by remember { mutableStateOf(false) }
  val context = LocalContext.current
  val known = schedule.wholeHouse || schedule.type == Schedule.ROOMS
  val map = state.map?.map
  val roomsHere =
      map != null && (schedule.mid == map.mid || (schedule.sid.isEmpty() && schedule.mid.isEmpty()))
  val visible = map?.rooms.orEmpty().map { it.mssid }
  val saving = schedule.sid in state.schedulesSaving
  LaunchedEffect(Unit) { session.loadMap() }

  AlertDialog(
      onDismissRequest = { if (!saving) onDismiss() },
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
            Switch(
                checked = draft.enabled,
                onCheckedChange = { draft = draft.copy(enabled = it) },
                enabled = !saving,
            )
          }
          TextButton(onClick = { pickingTime = true }, enabled = !saving) {
            Text("${stringResource(R.string.schedule_time)} ${draft.time}")
          }
          FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WEEK.forEachIndexed { index, day ->
              val on = draft.repeat.getOrNull(index) == '1'
              val name = day.getDisplayName(TextStyle.FULL, Locale.getDefault())
              FilterChip(
                  selected = on,
                  onClick = { draft = draft.withDay(index, !on) },
                  enabled = !saving,
                  label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                  modifier = Modifier.semantics { contentDescription = name },
              )
            }
          }
          Text(stringResource(R.string.schedule_what), style = MaterialTheme.typography.labelLarge)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = draft.wholeHouse,
                onClick = { draft = draft.cleaningWholeHouse() },
                enabled = !saving,
                label = { Text(stringResource(R.string.clean_type_auto)) },
            )
            FilterChip(
                selected = draft.type == Schedule.ROOMS,
                enabled = roomsHere && !saving,
                onClick = {
                  draft =
                      draft.cleaningRooms(draft.rooms.filter { it in visible }, map?.mid.orEmpty())
                },
                label = { Text(stringResource(R.string.clean_type_rooms)) },
            )
          }
          if (!known && draft.type == schedule.type) {
            Text(
                stringResource(R.string.schedule_other_type, Labels.cleanType(context, draft.type))
            )
          }
          if (map != null && !roomsHere) {
            Text(
                stringResource(
                    if (draft.type == Schedule.ROOMS) R.string.schedule_other_map
                    else R.string.schedule_other_map_whole
                )
            )
          } else if (draft.type == Schedule.ROOMS) {
            when {
              map != null ->
                  FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    map.rooms.forEach { room ->
                      val picked = room.mssid in draft.rooms
                      FilterChip(
                          selected = picked,
                          enabled = !saving,
                          onClick = {
                            val shown = draft.rooms.filter { it in visible }
                            draft =
                                draft.cleaningRooms(
                                    if (picked) shown - room.mssid else shown + room.mssid,
                                    map.mid,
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
              state.mapLoading -> Text(stringResource(R.string.map_loading))
              state.mapError != null -> {
                Text(Labels.of(context, state.mapError))
                TextButton(onClick = { session.loadMap(force = true) }, enabled = !saving) {
                  Text(stringResource(R.string.retry))
                }
              }
              else -> Text(stringResource(R.string.map_empty))
            }
          }
          if (schedule.sid.isNotEmpty()) {
            TextButton(onClick = { deleting = true }, enabled = !saving) {
              Text(stringResource(R.string.schedule_delete))
            }
          }
        }
      },
      confirmButton = {
        TextButton(
            enabled =
                !saving &&
                    draft.ready(visible.takeIf { roomsHere }) &&
                    (schedule.sid.isEmpty() || draft != schedule),
            onClick = { session.saveSchedule(schedule, draft, onSaved = onDismiss) },
        ) {
          Text(stringResource(R.string.schedule_save))
        }
      },
      dismissButton = {
        TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) }
      },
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
                deleting = false
                session.deleteSchedule(schedule.sid, onDeleted = onDismiss)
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
