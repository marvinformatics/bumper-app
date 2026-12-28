package com.velo.bumperapp.ui

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.hub.HubUrls
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Server

/** Pairing with the hub, or connecting straight to Bumper; then the robot to show. */
@Composable
fun ConnectionScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  var bumper by rememberSaveable { mutableStateOf(state.link is Link.Bumper) }

  Column(
      modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (bumper) BumperForm(state, session) else PairingForm(state, session)
    TextButton(onClick = { bumper = !bumper }) {
      Text(
          stringResource(
              if (bumper) R.string.connection_use_hub else R.string.connection_use_bumper
          )
      )
    }

    val devices =
        state.candidate?.devices
            ?: state.devices.takeIf { state.link != null && state.unreached == null }
    if (devices != null && !state.connecting) {
      Text(stringResource(R.string.connection_robots), style = MaterialTheme.typography.titleMedium)
      if (devices.isEmpty()) Text(stringResource(R.string.connection_no_robots))
      devices.forEach { device ->
        ListItem(
            headlineContent = { Text(device.label) },
            supportingContent = {
              Text(
                  listOfNotNull(
                          device.model,
                          device.serial,
                          stringResource(R.string.connection_offline).takeUnless { device.online },
                      )
                      .filter { it.isNotBlank() }
                      .joinToString(" · ")
              )
            },
            leadingContent = {
              RadioButton(selected = device.did == state.device?.did, onClick = null)
            },
            modifier = Modifier.clickable { session.select(device) },
        )
      }
    }
  }
}

/** A stored hub or Bumper server that didn't answer: the pairing stays, with a retry. */
@Composable
fun UnreachedScreen(state: UiState, unreached: Unreached, session: Session, modifier: Modifier) {
  val context = LocalContext.current
  val hub = state.link !is Link.Bumper
  Column(
      modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    val reason = unreached.reason
    Text(
        stringResource(
            when {
              reason == null && hub -> R.string.unreached_connecting_hub
              reason == null -> R.string.unreached_connecting_server
              hub -> R.string.unreached_hub
              else -> R.string.unreached_server
            }
        ),
        style = MaterialTheme.typography.titleLarge,
    )
    if (reason != null) {
      Text(
          stringResource(
              if (hub) R.string.unreached_hub_detail else R.string.unreached_server_detail
          )
      )
      Text(
          if (reason is Reason.Unreachable) stringResource(R.string.unreached_no_answer)
          else Labels.of(context, reason),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      if (reason != null) {
        Button(enabled = !unreached.trying, onClick = session::retry) {
          Text(stringResource(R.string.retry))
        }
      }
      TextButton(onClick = { session.editConnection(true) }) {
        Text(stringResource(R.string.unreached_change))
      }
      if (unreached.trying) CircularProgressIndicator()
    }
  }
}

@Composable
private fun PairingForm(state: UiState, session: Session) {
  var url by rememberSaveable { mutableStateOf(state.lanUrl.orEmpty()) }
  var phone by rememberSaveable { mutableStateOf(Build.MODEL.orEmpty()) }
  val login = loginFields(url, state.loginsUsed) { url = it }
  Text(stringResource(R.string.pairing_detail), style = MaterialTheme.typography.bodyMedium)
  OutlinedTextField(
      value = phone,
      onValueChange = { phone = it },
      label = { Text(stringResource(R.string.pairing_phone)) },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
  )
  Actions(state, session, enabled = login != null && phone.isNotBlank()) {
    login?.let { session.pair(it, phone.trim()) }
  }
}

@Composable
internal fun loginFields(url: String, used: Int, onUrl: (String) -> Unit): LanLogin? {
  var user by rememberSaveable { mutableStateOf("") }
  var password by remember(used) { mutableStateOf("") }
  val valid = HubUrls.isLan(url)
  OutlinedTextField(
      value = url,
      onValueChange = onUrl,
      label = { Text(stringResource(R.string.pairing_url)) },
      placeholder = { Text(stringResource(R.string.pairing_url_hint)) },
      isError = url.isNotBlank() && !valid,
      supportingText = {
        if (url.isNotBlank() && !valid) Text(stringResource(R.string.pairing_invalid_url))
      },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
      modifier = Modifier.fillMaxWidth(),
  )
  OutlinedTextField(
      value = user,
      onValueChange = { user = it },
      label = { Text(stringResource(R.string.pairing_user)) },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
  )
  OutlinedTextField(
      value = password,
      onValueChange = { password = it },
      label = { Text(stringResource(R.string.pairing_password)) },
      singleLine = true,
      visualTransformation = PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      modifier = Modifier.fillMaxWidth(),
  )
  return LanLogin(url.trim(), user.trim(), password).takeIf {
    valid && it.user.isNotEmpty() && it.password.isNotEmpty()
  }
}

@Composable
private fun BumperForm(state: UiState, session: Session) {
  var url by rememberSaveable { mutableStateOf(state.server?.url.orEmpty()) }
  var user by rememberSaveable { mutableStateOf(state.server?.user.orEmpty()) }
  var password by remember { mutableStateOf(state.server?.password.orEmpty()) }
  val validUrl = url.trim().let { it.startsWith("http://") || it.startsWith("https://") }

  OutlinedTextField(
      value = url,
      onValueChange = { url = it },
      label = { Text(stringResource(R.string.connection_url)) },
      placeholder = { Text(stringResource(R.string.connection_url_hint)) },
      isError = url.isNotBlank() && !validUrl,
      supportingText = {
        if (url.isNotBlank() && !validUrl) Text(stringResource(R.string.connection_invalid_url))
      },
      singleLine = true,
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
      modifier = Modifier.fillMaxWidth(),
  )
  OutlinedTextField(
      value = user,
      onValueChange = { user = it },
      label = { Text(stringResource(R.string.connection_user)) },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
  )
  OutlinedTextField(
      value = password,
      onValueChange = { password = it },
      label = { Text(stringResource(R.string.connection_password)) },
      singleLine = true,
      visualTransformation = PasswordVisualTransformation(),
      keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      modifier = Modifier.fillMaxWidth(),
  )
  if (url.trim().startsWith("http://") && (user.isNotBlank() || password.isNotEmpty())) {
    Text(
        stringResource(R.string.connection_cleartext_warning),
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
  }
  Actions(state, session, enabled = validUrl, connect = R.string.connection_connect) {
    session.connect(Server(url.trim(), user.trim(), password))
  }
}

@Composable
private fun Actions(
    state: UiState,
    session: Session,
    enabled: Boolean,
    connect: Int = R.string.pairing_pair,
    onConnect: () -> Unit,
) {
  Row(
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Button(enabled = enabled && !state.connecting, onClick = onConnect) {
      Text(stringResource(connect))
    }
    if (state.configured) {
      TextButton(onClick = { session.editConnection(false) }) {
        Text(stringResource(R.string.cancel))
      }
    }
    if (state.connecting) CircularProgressIndicator()
  }
}
