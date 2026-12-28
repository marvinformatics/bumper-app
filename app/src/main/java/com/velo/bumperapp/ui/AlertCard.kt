package com.velo.bumperapp.ui

import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.map.PointMm
import java.util.Date

/** The tapped notification, above every screen until closed, with what the app found about it. */
@Composable
internal fun AlertCard(
    alert: AlertUi,
    state: UiState,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    beside: Dp? = null,
) {
  val context = LocalContext.current
  val tap = alert.tap
  val shownOnMap = alert.found == AlertFound.SHOWN && state.device?.did == alert.spot?.robot
  val otherMap = shownOnMap && state.map?.map?.mid.let { it != null && it != alert.spot?.map }
  val unknown =
      tap.robot != null && state.devices.isNotEmpty() && state.devices.none { it.did == tap.robot }
  val notes = buildList {
    if (alert.kept) add(stringResource(R.string.alert_kept, alert.robotName ?: tap.robot.orEmpty()))
    if (unknown) add(stringResource(R.string.alert_unknown))
    when {
      otherMap -> add(stringResource(R.string.alert_other_map))
      shownOnMap -> {
        val at = alert.spot?.robotAt
        add(
            if (at == null) stringResource(R.string.alert_legend)
            else
                stringResource(
                    R.string.alert_legend_at,
                    DateFormat.getTimeFormat(context).format(Date(at * 1000)),
                )
        )
      }
      alert.found == AlertFound.LOADING -> add(stringResource(R.string.alert_loading))
      alert.found == AlertFound.NO_POSITION -> add(stringResource(R.string.alert_no_position))
      alert.found == AlertFound.OUT_OF_REACH -> add(stringResource(R.string.alert_out_of_reach))
      else -> {}
    }
  }
  val saved = alert.picture?.takeIf { alert.found != AlertFound.SHOWN }
  Card(
      modifier = modifier.fillMaxWidth().padding(8.dp).testTag(ALERT_CARD_TAG),
      colors =
          CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
  ) {
    Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp)) {
      Row {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 8.dp),
            Arrangement.spacedBy(4.dp),
        ) {
          Text(
              alert.robotName?.let { stringResource(R.string.alert_from, it, tap.title) }
                  ?: tap.title,
              style = MaterialTheme.typography.titleSmall,
          )
          if (tap.text.isNotEmpty()) {
            Text(
                tap.text,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = TEXT_LINES,
                overflow = TextOverflow.Ellipsis,
            )
          }
          notes.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        if (beside != null) saved?.let { Picture(it, Modifier.padding(top = 12.dp).size(beside)) }
        IconButton(onClick = onDismiss) {
          Icon(Icons.Filled.Close, stringResource(R.string.alert_dismiss))
        }
      }
      if (beside == null) {
        saved?.let {
          Picture(
              it,
              Modifier.padding(top = 4.dp, end = 12.dp)
                  .weight(1f, fill = false)
                  .align(Alignment.CenterHorizontally)
                  .widthIn(max = PICTURE_MAX_DP.dp)
                  .aspectRatio(1f, matchHeightConstraintsFirst = true),
          )
        }
      }
    }
  }
}

@Composable
private fun Picture(image: ImageBitmap, modifier: Modifier) =
    Image(image, stringResource(R.string.alert_saved_picture), modifier)

/** Where the robot was at the tapped alert, when it is on the map shown now. */
internal fun UiState.alertSpot(): PointMm? =
    alert
        ?.takeIf { it.found == AlertFound.SHOWN }
        ?.spot
        ?.takeIf { it.robot == device?.did && it.map != null && it.map == map?.map?.mid }
        ?.positions
        ?.robot

internal const val ALERT_CARD_TAG = "alert-card"
private const val PICTURE_MAX_DP = 480
private const val TEXT_LINES = 4

internal const val ALERT_CARD_SHARE = 0.75f
internal const val ALERT_CARD_SHARE_BESIDE_MAP = 0.4f
