package com.velo.bumperapp.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.BuildConfig
import com.velo.bumperapp.R
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Consumable
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.model.Schedule
import java.net.URI
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  LaunchedEffect(state.device) { session.refreshOverview() }
  val overview = state.overview
  var resetting by remember { mutableStateOf<Consumable?>(null) }
  var editingTime by remember { mutableStateOf<Boolean?>(null) }
  var editingSchedule by remember { mutableStateOf<Schedule?>(null) }

  Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
    if (overview == null) {
      LinearProgressIndicator(Modifier.fillMaxWidth())
      AppSection(state.link)
      return@Column
    }
    val settings = overview.settings

    settings.dnd?.let { dnd ->
      Toggle(stringResource(R.string.settings_dnd), null, dnd.enabled) {
        session.setDnd(dnd.copy(enabled = it))
      }
      Row(
          Modifier.padding(horizontal = 16.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        TextButton(onClick = { editingTime = true }) {
          Text("${stringResource(R.string.settings_dnd_start)} ${dnd.start}")
        }
        TextButton(onClick = { editingTime = false }) {
          Text("${stringResource(R.string.settings_dnd_end)} ${dnd.end}")
        }
      }
    }
    settings.volume?.let { volume ->
      var value by remember(volume) { mutableFloatStateOf(volume.toFloat()) }
      ListItem(
          headlineContent = { Text(stringResource(R.string.settings_volume)) },
          supportingContent = {
            Slider(
                value = value,
                onValueChange = { value = it },
                onValueChangeFinished = { session.setVolume(value.roundToInt()) },
                valueRange = 0f..settings.volumeMax.toFloat(),
                steps = (settings.volumeMax - 1).coerceAtLeast(0),
            )
          },
      )
    }
    settings.continuousCleaning?.let {
      Toggle(
          stringResource(R.string.settings_continuous),
          stringResource(R.string.settings_continuous_detail),
          it,
          session::setContinuousCleaning,
      )
    }
    settings.advancedMode?.let {
      Toggle(stringResource(R.string.settings_advanced), null, it, session::setAdvancedMode)
    }
    settings.trueDetect?.let {
      Toggle(
          stringResource(R.string.settings_true_detect),
          stringResource(R.string.settings_true_detect_detail),
          it,
          session::setTrueDetect,
      )
    }
    settings.autoEmpty?.let {
      Toggle(stringResource(R.string.settings_auto_empty), null, it, session::setAutoEmpty)
    }
    settings.doubleClean?.let {
      Toggle(
          stringResource(R.string.settings_double_clean),
          stringResource(R.string.settings_double_clean_detail),
          it,
          session::setDoubleClean,
      )
    }

    if (overview.consumables.isNotEmpty()) {
      Section(stringResource(R.string.settings_consumables))
      overview.consumables.forEach { consumable ->
        ListItem(
            headlineContent = { Text(stringResource(Labels.of(consumable.type))) },
            supportingContent = {
              Column {
                Text(stringResource(R.string.settings_consumable_left, consumable.percent))
                LinearProgressIndicator(
                    progress = { consumable.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
              }
            },
            trailingContent = {
              TextButton(onClick = { resetting = consumable }) {
                Text(stringResource(R.string.settings_reset))
              }
            },
        )
      }
    }

    overview.totals?.let {
      Section(stringResource(R.string.settings_totals))
      ListItem(
          headlineContent = {
            Text(
                stringResource(
                    R.string.settings_totals_line,
                    it.areaM2,
                    it.seconds / 3600,
                    it.count,
                )
            )
          }
      )
    }

    if (state.device?.can(Device.SCHEDULES) != false)
        Schedules(state, session, overview) {
          editingSchedule = it
        }

    overview.net?.let {
      Section(stringResource(R.string.settings_network))
      ListItem(
          headlineContent = { Text(it.ssid) },
          supportingContent = {
            Text(stringResource(R.string.settings_network_line, it.ip, it.mac, it.rssi))
          },
      )
    }

    if (state.paired) PhonesSection(state, session)
    AppSection(state.link)
  }

  resetting?.let { consumable ->
    val name = stringResource(Labels.of(consumable.type))
    AlertDialog(
        onDismissRequest = { resetting = null },
        title = { Text(stringResource(R.string.settings_reset_title, name)) },
        text = { Text(stringResource(R.string.settings_reset_detail)) },
        confirmButton = {
          TextButton(
              onClick = {
                session.resetConsumable(consumable.type)
                resetting = null
              }
          ) {
            Text(stringResource(R.string.settings_reset))
          }
        },
        dismissButton = {
          TextButton(onClick = { resetting = null }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }

  editingSchedule?.let { schedule ->
    ScheduleDialog(
        schedule = schedule,
        state = state,
        session = session,
        onDismiss = { if (editingSchedule === schedule) editingSchedule = null },
    )
  }

  val dnd = overview?.settings?.dnd
  val start = editingTime
  if (dnd != null && start != null) {
    TimeDialog(
        if (start) dnd.start else dnd.end,
        onDismiss = { editingTime = null },
        onConfirm = {
          session.setDnd(if (start) dnd.copy(start = it) else dnd.copy(end = it))
          editingTime = null
        },
    )
  }
}

@Composable
private fun Schedules(
    state: UiState,
    session: Session,
    overview: Overview,
    onEdit: (Schedule) -> Unit,
) {
  Section(stringResource(R.string.settings_schedules))
  if (overview.schedules.isEmpty()) {
    ListItem(headlineContent = { Text(stringResource(R.string.settings_no_schedules)) })
  }
  overview.schedules.forEach { schedule ->
    val context = LocalContext.current
    val days = days(schedule)
    val switchLabel = stringResource(R.string.schedule_switch, schedule.time.toString(), days)
    val editable = schedule.sid.isNotEmpty() && schedule.sid !in state.schedulesSaving
    ListItem(
        headlineContent = {
          Text(
              listOfNotNull(
                      schedule.time.toString(),
                      Labels.cleanType(context, schedule.type).ifBlank { null },
                  )
                  .joinToString(" · ")
          )
        },
        supportingContent = { Text(days) },
        trailingContent = {
          Switch(
              checked = schedule.enabled,
              onCheckedChange = { session.switchSchedule(schedule, it) },
              enabled = editable,
              modifier = Modifier.semantics { contentDescription = switchLabel },
          )
        },
        modifier =
            Modifier.clickable(
                enabled = editable,
                onClickLabel = stringResource(R.string.schedule_edit),
            ) {
              onEdit(schedule)
            },
    )
  }
  TextButton(
      onClick = { onEdit(Schedule.new(ClockTime(NEW_SCHEDULE_HOUR, 0))) },
      modifier = Modifier.padding(horizontal = 8.dp),
  ) {
    Text(stringResource(R.string.schedule_add))
  }
}

@Composable
private fun PhonesSection(state: UiState, session: Session) {
  Section(stringResource(R.string.phones_title))
  DisposableEffect(session) { onDispose { session.closePhones() } }
  val phones = state.phones
  if (phones == null) {
    var url by rememberSaveable { mutableStateOf(state.lanUrl.orEmpty()) }
    Column(
        Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Text(stringResource(R.string.phones_detail), style = MaterialTheme.typography.bodySmall)
      val login = loginFields(url, state.loginsUsed) { url = it }
      TextButton(
          enabled = login != null && !state.phonesLoading,
          onClick = { login?.let(session::listPhones) },
      ) {
        Text(stringResource(R.string.phones_list))
      }
    }
    return
  }
  var revoking by remember { mutableStateOf<Phone?>(null) }
  phones.list.forEach { phone ->
    val mine = phone.id == phones.mine
    ListItem(
        headlineContent = {
          Text(if (mine) stringResource(R.string.phones_this, phone.name) else phone.name)
        },
        supportingContent = {
          Text(stringResource(R.string.phones_paired_at, date(phone.pairedAtEpochSeconds)))
        },
        trailingContent = {
          TextButton(enabled = !state.phonesLoading, onClick = { revoking = phone }) {
            Text(stringResource(R.string.phones_revoke))
          }
        },
    )
  }
  TextButton(onClick = session::closePhones, modifier = Modifier.padding(horizontal = 8.dp)) {
    Text(stringResource(R.string.phones_done))
  }
  revoking?.let { phone ->
    AlertDialog(
        onDismissRequest = { revoking = null },
        title = { Text(stringResource(R.string.phones_revoke_title, phone.name)) },
        text = {
          Text(
              stringResource(
                  if (phone.id == phones.mine) R.string.phones_revoke_this
                  else R.string.phones_revoke_detail
              )
          )
        },
        confirmButton = {
          TextButton(
              onClick = {
                session.revokePhone(phone.id)
                revoking = null
              }
          ) {
            Text(stringResource(R.string.phones_revoke))
          }
        },
        dismissButton = {
          TextButton(onClick = { revoking = null }) { Text(stringResource(R.string.cancel)) }
        },
    )
  }
}

private fun date(epochSeconds: Long): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
        .format(Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()))

private const val NEW_SCHEDULE_HOUR = 9

@Composable
private fun days(schedule: Schedule): String {
  if (schedule.repeat.all { it == '1' }) return stringResource(R.string.settings_every_day)
  return schedule.repeat
      .mapIndexedNotNull { index, flag ->
        WEEK.getOrNull(index)
            ?.takeIf { flag == '1' }
            ?.getDisplayName(TextStyle.SHORT, Locale.getDefault())
      }
      .joinToString(" ")
}

@Composable
private fun AppSection(link: Link?) {
  Section(stringResource(R.string.settings_app))
  ListItem(
      headlineContent = { Text(stringResource(R.string.settings_version)) },
      supportingContent = { Text(BuildConfig.VERSION_NAME) },
  )
  val (via, url) =
      when (link) {
        is Link.Hub -> R.string.settings_via_hub to link.hub.url
        is Link.Bumper -> R.string.settings_via_bumper to link.server.url
        null -> return
      }
  val host = runCatching { URI(url).host }.getOrNull()
  if (host.isNullOrBlank()) return
  ListItem(
      headlineContent = { Text(stringResource(via)) },
      supportingContent = { Text(host) },
  )
}

@Composable
private fun Section(title: String) {
  HorizontalDivider(Modifier.padding(top = 8.dp))
  Text(
      title,
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp),
  )
}

@Composable
private fun Toggle(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
  ListItem(
      headlineContent = { Text(title) },
      supportingContent = detail?.let { { Text(it) } },
      trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
  )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimeDialog(initial: ClockTime, onDismiss: () -> Unit, onConfirm: (ClockTime) -> Unit) {
  val picker = rememberTimePickerState(initial.hour, initial.minute, is24Hour = true)
  AlertDialog(
      onDismissRequest = onDismiss,
      text = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) { TimePicker(picker) }
      },
      confirmButton = {
        TextButton(onClick = { onConfirm(ClockTime(picker.hour, picker.minute)) }) {
          Text(stringResource(R.string.ok))
        }
      },
      dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
  )
}
