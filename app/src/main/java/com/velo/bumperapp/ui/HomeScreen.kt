package com.velo.bumperapp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.push.RobotErrors

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  val context = LocalContext.current
  val status = state.status
  val activity = status?.activity ?: Activity.UNKNOWN
  val settings = state.overview?.settings

  Column(
      modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    Card(Modifier.fillMaxWidth()) {
      Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (status == null && state.statusError == null)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(Labels.of(activity)), style = MaterialTheme.typography.headlineSmall)
        status?.cleanType?.takeIf { activity.busy }?.let { Text(Labels.cleanType(context, it)) }
        status?.battery?.let { Text(stringResource(R.string.home_battery, it)) }
        if (status?.areaM2 != null && status.seconds != null) {
          Text(stringResource(R.string.home_progress, status.areaM2, status.seconds / 60))
        }
        if (!status?.errors.isNullOrEmpty()) {
          Text(
              stringResource(
                  R.string.home_errors,
                  status.errors.joinToString(", ") {
                    RobotErrors.of(context, it, state.device?.kind ?: Device.ECOVACS)
                  },
              ),
              color = MaterialTheme.colorScheme.error,
          )
        }
        state.statusError?.let {
          Text(
              stringResource(R.string.home_status_failed, Labels.of(context, it)),
              color = MaterialTheme.colorScheme.error,
          )
        }
      }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = session::cleanAll, enabled = !activity.busy) {
        Text(stringResource(R.string.home_clean_all))
      }
      if (activity == Activity.PAUSED) {
        Button(onClick = session::resume) { Text(stringResource(R.string.home_resume)) }
      } else {
        FilledTonalButton(onClick = session::pause, enabled = activity == Activity.CLEANING) {
          Text(stringResource(R.string.home_pause))
        }
      }
      FilledTonalButton(onClick = session::stop, enabled = activity.busy) {
        Text(stringResource(R.string.home_stop))
      }
      FilledTonalButton(
          onClick = session::returnToDock,
          enabled = activity != Activity.DOCKED && activity != Activity.CHARGING,
      ) {
        Text(stringResource(R.string.home_dock))
      }
      FilledTonalButton(onClick = session::locate) { Text(stringResource(R.string.home_locate)) }
    }

    settings?.suction?.let { current ->
      Choice(
          stringResource(R.string.home_suction),
          settings.suctions,
          current,
          { stringResource(Labels.of(it)) },
          session::setSuction,
      )
    }
    settings?.mode?.let { current ->
      Choice(
          stringResource(R.string.home_mode),
          CleanMode.entries,
          current,
          { stringResource(Labels.of(it)) },
          session::setMode,
      )
    }
    settings?.water?.let { current ->
      Choice(
          stringResource(R.string.home_water),
          settings.waters,
          current,
          { stringResource(Labels.of(it)) },
          session::setWater,
          enabled = settings.mopAttached,
      )
      if (!settings.mopAttached) {
        Text(stringResource(R.string.home_water_no_mop), style = MaterialTheme.typography.bodySmall)
      }
    }
    settings?.passes?.let { current ->
      Choice(
          stringResource(R.string.home_passes),
          listOf(1, 2),
          current,
          { "$it" },
          session::setPasses,
      )
    }
  }
}

@Composable
private fun <T> Choice(
    title: String,
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text(title, style = MaterialTheme.typography.titleSmall)
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
      options.forEachIndexed { index, option ->
        SegmentedButton(
            selected = option == selected,
            onClick = { if (option != selected) onSelect(option) },
            shape = SegmentedButtonDefaults.itemShape(index, options.size),
            enabled = enabled,
        ) {
          Text(label(option))
        }
      }
    }
  }
}
