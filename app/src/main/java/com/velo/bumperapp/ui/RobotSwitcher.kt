package com.velo.bumperapp.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device

/** The top bar's title: the shown robot's name, opening a menu of the others when there are any. */
@Composable
internal fun RobotTitle(
    device: Device,
    devices: List<Device>,
    enabled: Boolean,
    onOpen: () -> Unit,
    onPick: (Device) -> Unit,
) {
  if (devices.size < 2) {
    Text(device.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    return
  }
  var open by remember { mutableStateOf(false) }
  val label = stringResource(R.string.robot_switch, device.label)
  val titleStyle = LocalTextStyle.current
  Box {
    TextButton(
        onClick = {
          onOpen()
          open = true
        },
        enabled = enabled,
        colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
        contentPadding =
            PaddingValues(
                start = 0.dp,
                top = ButtonDefaults.TextButtonContentPadding.calculateTopPadding(),
                end = 4.dp,
                bottom = ButtonDefaults.TextButtonContentPadding.calculateBottomPadding(),
            ),
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label },
    ) {
      Text(
          device.label,
          style = titleStyle,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
      )
      Icon(Icons.Filled.ArrowDropDown, null)
    }
    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
      devices.forEach { other ->
        val current = other.did == device.did
        DropdownMenuItem(
            text = {
              Text(
                  stringResource(
                      R.string.robot_entry,
                      other.label,
                      stringResource(
                          if (other.online) R.string.robot_online else R.string.connection_offline
                      ),
                  )
              )
            },
            onClick = {
              open = false
              if (!current) onPick(other)
            },
            leadingIcon = {
              Icon(Icons.Filled.Check, null, Modifier.alpha(if (current) 1f else 0f))
            },
            modifier = Modifier.semantics { selected = current },
        )
      }
    }
  }
}
