package com.velo.bumperapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velo.bumperapp.BumperApp
import com.velo.bumperapp.R

/** The single activity; hosts the Compose screens. */
class MainActivity : ComponentActivity() {
  private val viewModel: AppViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) askToNotify()
    setContent { BumperTheme { App(viewModel.session) } }
  }

  private fun askToNotify() {
    if (
        (application as? BumperApp)?.pushConfig == null ||
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
  }
}

private enum class Tab(val icon: ImageVector, val label: Int) {
  HOME(Icons.Filled.Home, R.string.tab_home),
  MAP(Icons.Filled.Place, R.string.tab_map),
  SETTINGS(Icons.Filled.Settings, R.string.tab_settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun App(session: Session) {
  val state by session.state.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val snackbar = remember { SnackbarHostState() }
  var tab by rememberSaveable { mutableStateOf(Tab.HOME) }

  LifecycleStartEffect(session) {
    session.setForeground(true)
    onStopOrDispose { session.setForeground(false) }
  }

  LaunchedEffect(state.message) {
    val message = state.message ?: return@LaunchedEffect
    session.messageShown()
    snackbar.showSnackbar(
        when (message) {
          is Message.Failure -> Labels.of(context, message.reason)
          is Message.Done -> context.getString(message.text)
          Message.MapChangedMidGesture -> context.getString(R.string.map_changed)
          is Message.ZonesNotSaved -> context.getString(message.text)
        }
    )
  }

  val device = state.device
  fun back() = AppBack.of(state.device != null, state.editingConnection, tab == Tab.HOME)
  BackHandler(enabled = back() != null) {
    when (back() ?: return@BackHandler) {
      AppBack.CANCEL_EDIT -> session.editConnection(false)
      AppBack.HOME -> tab = Tab.HOME
    }
  }

  Scaffold(
      snackbarHost = { SnackbarHost(snackbar) },
      topBar = {
        TopAppBar(
            title = { Text(device?.label ?: stringResource(R.string.connection_title)) },
            actions = {
              if (device != null && !state.editingConnection) {
                IconButton(onClick = { session.editConnection(true) }) {
                  Icon(Icons.Filled.Edit, stringResource(R.string.connection_change))
                }
              }
            },
        )
      },
      bottomBar = {
        if (device != null && !state.editingConnection) {
          NavigationBar {
            Tab.entries.forEach {
              NavigationBarItem(
                  selected = tab == it,
                  onClick = { tab = it },
                  icon = { Icon(it.icon, null) },
                  label = { Text(stringResource(it.label)) },
              )
            }
          }
        }
      },
  ) { padding ->
    val modifier = Modifier.padding(padding)
    if (device == null || state.editingConnection) {
      ConnectionScreen(state, session, modifier)
    } else {
      when (tab) {
        Tab.HOME -> HomeScreen(state, session, modifier)
        Tab.MAP -> MapScreen(state, session, modifier)
        Tab.SETTINGS -> SettingsScreen(state, session, modifier)
      }
    }
  }
}

@Composable
private fun BumperTheme(content: @Composable () -> Unit) {
  val dark = isSystemInDarkTheme()
  val context = LocalContext.current
  val colors =
      when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
      }
  MaterialTheme(colorScheme = colors, content = content)
}
