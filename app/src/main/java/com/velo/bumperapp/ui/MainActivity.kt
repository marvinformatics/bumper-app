package com.velo.bumperapp.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velo.bumperapp.BumperApp
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.push.AlertTap

/** The single activity; hosts the Compose screens. */
class MainActivity : ComponentActivity() {
  private val viewModel: AppViewModel by viewModels()

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    if (savedInstanceState == null) askToNotify()
    AlertTap.launched(intent, savedInstanceState != null, AlertTap.secret(this))
        ?.let(viewModel.session::openAlert)
    setContent { BumperTheme { App(viewModel.session) } }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    AlertTap.launched(intent, false, AlertTap.secret(this))?.let(viewModel.session::openAlert)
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

private val CARD_FRAME = 40.dp

internal const val APP_CONTENT_TAG = "app-content"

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
  DisposableEffect(session) {
    val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val back =
        object : ConnectivityManager.NetworkCallback() {
          override fun onAvailable(network: Network) = session.networkChanged(network)

          override fun onLost(network: Network) = session.networkChanged(null)
        }
    connectivity.registerDefaultNetworkCallback(back, Handler(Looper.getMainLooper()))
    onDispose { connectivity.unregisterNetworkCallback(back) }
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
  val tabs = Tab.entries.filter { it != Tab.MAP || device?.can(Device.MAP) == true }
  val shown = tab.takeIf { it in tabs } ?: Tab.HOME
  LaunchedEffect(device?.did) { if (device != null) tab = shown }
  val alert = state.alert
  LaunchedEffect(state.alertTab) {
    val open = state.alertTab ?: return@LaunchedEffect
    tab = if (open == AlertTab.MAP) Tab.MAP else Tab.HOME
    session.alertTabOpened()
  }
  fun back() =
      AppBack.of(state.configured, state.editingConnection, shown == Tab.HOME, alert != null)
  BackHandler(enabled = back() != null) {
    when (back() ?: return@BackHandler) {
      AppBack.CLOSE_ALERT -> session.dismissAlert()
      AppBack.CANCEL_EDIT -> session.editConnection(false)
      AppBack.HOME -> tab = Tab.HOME
    }
  }

  Scaffold(
      snackbarHost = { SnackbarHost(snackbar) },
      topBar = {
        TopAppBar(
            title = {
              if (device != null && !state.editingConnection) {
                RobotTitle(
                    device,
                    state.devices,
                    enabled = !state.zonesSaving && state.schedulesSaving.isEmpty(),
                    onOpen = session::refreshRobots,
                    onPick = session::select,
                )
              } else {
                Text(
                    device?.label
                        ?: state.unreached?.let { it.robot ?: stringResource(R.string.app_name) }
                        ?: stringResource(
                            if (state.link is Link.Bumper) R.string.connection_title
                            else R.string.pairing_title
                        )
                )
              }
            },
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
            tabs.forEach {
              NavigationBarItem(
                  selected = shown == it,
                  onClick = { tab = it },
                  icon = { Icon(it.icon, null) },
                  label = { Text(stringResource(it.label)) },
              )
            }
          }
        }
      },
  ) { padding ->
    BoxWithConstraints(Modifier.padding(padding).fillMaxSize().testTag(APP_CONTENT_TAG)) {
      val wide = maxWidth > maxHeight
      val liveMap = state.map != null && device != null && !state.editingConnection
      val cap = maxHeight * if (wide && liveMap) ALERT_CARD_SHARE_BESIDE_MAP else ALERT_CARD_SHARE
      Column(Modifier.fillMaxSize()) {
        val beside = (cap - CARD_FRAME).takeIf { wide }
        alert?.let {
          AlertCard(it, state, session::dismissAlert, Modifier.heightIn(max = cap), beside)
        }
        val modifier = Modifier.weight(1f)
        val unreached = state.unreached
        if (device == null && unreached != null && !state.editingConnection) {
          UnreachedScreen(state, unreached, session, modifier)
        } else if (device == null || state.editingConnection) {
          ConnectionScreen(state, session, modifier)
        } else {
          key(device.did) {
            when (shown) {
              Tab.HOME -> HomeScreen(state, session, modifier)
              Tab.MAP -> MapScreen(state, session, modifier)
              Tab.SETTINGS -> SettingsScreen(state, session, modifier)
            }
          }
        }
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
