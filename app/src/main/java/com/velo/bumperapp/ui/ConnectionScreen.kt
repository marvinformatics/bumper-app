package com.velo.bumperapp.ui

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Server

@Composable
fun ConnectionScreen(state: UiState, session: Session, modifier: Modifier = Modifier) {
  var url by rememberSaveable { mutableStateOf(state.server?.url.orEmpty()) }
  var user by rememberSaveable { mutableStateOf(state.server?.user.orEmpty()) }
  var password by remember { mutableStateOf(state.server?.password.orEmpty()) }
  val validUrl = url.trim().let { it.startsWith("http://") || it.startsWith("https://") }

  Column(
      modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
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
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
      Button(
          enabled = validUrl && !state.connecting,
          onClick = { session.connect(Server(url.trim(), user.trim(), password)) },
      ) {
        Text(stringResource(R.string.connection_connect))
      }
      if (state.device != null) {
        TextButton(onClick = { session.editConnection(false) }) {
          Text(stringResource(R.string.cancel))
        }
      }
      if (state.connecting) CircularProgressIndicator()
    }

    val devices = state.candidate?.devices ?: state.devices.takeIf { state.server != null }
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
