package com.velo.bumperapp.ui

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.bumper.LocalRoomNames
import com.velo.bumperapp.hub.HubUrls
import com.velo.bumperapp.map.MapFrame
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Trace
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.model.Settings
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import com.velo.bumperapp.push.AlertSnapshot
import com.velo.bumperapp.push.AlertTap
import com.velo.bumperapp.robot.CleaningRobot
import com.velo.bumperapp.robot.Remote
import com.velo.bumperapp.robot.ZonesFailure
import com.velo.bumperapp.store.TokenUnreadable
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A map ready to draw: the model, its crop and the floor image. */
class MapUi(val map: RobotMap, val frame: MapFrame, val image: ImageBitmap)

/** Something to tell the user once, in a snackbar. */
sealed interface Message {
  /** A call failed. */
  data class Failure(val reason: BumperException.Reason) : Message

  /** A command was accepted. */
  data class Done(@param:StringRes val text: Int) : Message

  /** A tap or rectangle was dropped because the map changed before it ended. */
  data object MapChangedMidGesture : Message

  /** Saving no-go zones stopped early, for the reason `text` names. */
  data class ZonesNotSaved(@param:StringRes val text: Int) : Message
}

/** The tab a tap opens, once. */
enum class AlertTab {
  HOME,
  MAP,
}

/** How much of a tapped alert's position the app found. */
enum class AlertFound {
  NONE,
  LOADING,
  SHOWN,
  NO_POSITION,
  OUT_OF_REACH,
}

/** A tapped notification on screen; [kept] while unsaved no-go zones keep its robot unselected. */
data class AlertUi(
    val tap: AlertTap,
    val robotName: String?,
    val found: AlertFound,
    val opened: Int,
    val spot: AlertSnapshot? = null,
    val kept: Boolean = false,
    val picture: ImageBitmap? = null,
)

/** A stored hub or server not reached yet; [reason] is null until the first try fails. */
data class Unreached(val robot: String?, val reason: BumperException.Reason?, val trying: Boolean)

/** A hub or server just connected to, not chosen until one of its robots is selected. */
data class Candidate(val link: Link, val devices: List<Device>)

/** The hub's paired phones, read with the username and password typed for it. */
data class Phones(val list: List<Phone>, val login: LanLogin, val mine: String?)

/** Everything the screens show. */
data class UiState(
    val link: Link? = null,
    val devices: List<Device> = emptyList(),
    val candidate: Candidate? = null,
    val device: Device? = null,
    val editingConnection: Boolean = false,
    val connecting: Boolean = false,
    val lanUrl: String? = null,
    val status: Status? = null,
    val statusError: BumperException.Reason? = null,
    val overview: Overview? = null,
    val map: MapUi? = null,
    val mapLoading: Boolean = false,
    val mapEmpty: Boolean = false,
    val mapError: BumperException.Reason? = null,
    val roomNames: Map<String, String> = emptyMap(),
    val schedulesSaving: Set<String> = emptySet(),
    val zonesSaving: Boolean = false,
    val zoneDraft: ZoneDraft? = null,
    val phones: Phones? = null,
    val phonesLoading: Boolean = false,
    val loginsUsed: Int = 0,
    val message: Message? = null,
    val alert: AlertUi? = null,
    val alertTab: AlertTab? = null,
    val unreached: Unreached? = null,
) {
  val configured: Boolean
    get() = device != null || unreached != null || editingConnection

  val server: Server?
    get() = ((candidate?.link ?: link) as? Link.Bumper)?.server

  val paired: Boolean
    get() = link is Link.Hub
}

/** What the session keeps between launches. */
interface SessionStore : LocalRoomNames {
  var server: Server?
  var hub: HubLink?
  var deviceId: String?
  var lanUrl: String?
  var phoneId: String?

  fun keptRoomNames(): Map<String, Map<String, String>>

  fun forgetRoomNames(mid: String)

  fun rememberRobots(devices: List<Device>) {}

  fun robotName(id: String): String? = null

  fun keptPicture(alert: String): Bitmap? = null
}

/**
 * The connection to the chosen robot. Work for a robot (polling, the map, commands) runs under a
 * job that selecting another robot cancels; status is polled only while in the foreground.
 */
class Session(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val store: SessionStore,
    private val remote: Remote,
    private val render: suspend (RobotMap) -> MapUi?,
) {
  private var tokenUnreadable = false
  private var taps = 0
  private val _state =
      MutableStateFlow(
          saved().let { UiState(link = it, lanUrl = store.lanUrl, unreached = trying(it)) }
      )
  val state: StateFlow<UiState> = _state.asStateFlow()

  private var robot: CleaningRobot? = null
  private var robotJob: Job? = null
  private var poller: Job? = null
  private var foreground = false
  private var retryWait: Job? = null
  private var retryDue = false
  private var retries = 0
  private var network: Any? = null
  private var overviewGeneration = 0
  private var switching = emptyMap<String, Boolean>()

  private fun saved(): Link? {
    val hub =
        try {
          store.hub
        } catch (_: TokenUnreadable) {
          tokenUnreadable = true
          null
        }
    return hub?.let(Link::Hub) ?: store.server?.let(Link::Bumper)
  }

  /** Reconnects to the saved hub or server and robot, if any. */
  fun start() {
    val saved = saved()
    _state.update { it.copy(link = saved, unreached = it.unreached ?: trying(saved)) }
    if (tokenUnreadable) fail(Reason.TokenUnreadable)
    reconnect(saved)
  }

  private fun trying(link: Link?): Unreached? {
    val did = store.deviceId
    if (link == null || did == null && link !is Link.Hub) return null
    return Unreached(did?.let(store::robotName), null, trying = true)
  }

  /** Tries the stored hub or server again, if it didn't answer. */
  fun retry() {
    val current = _state.value
    val unreached = current.unreached ?: return
    if (unreached.reason == null || unreached.trying || current.editingConnection) return
    retryDue = false
    _state.update { it.copy(unreached = unreached.copy(trying = true)) }
    reconnect(saved())
  }

  /** The phone's default network is now [network], or none; a new one is worth a retry. */
  fun networkChanged(network: Any?) {
    val changed = network != this.network
    this.network = network
    if (changed && network != null) retry()
  }

  private fun waitToRetry() {
    retryWait?.cancel()
    retryDue = false
    val seconds = RETRY_SECONDS[minOf(retries++, RETRY_SECONDS.lastIndex)]
    retryWait = scope.launch {
      delay(seconds * 1_000L)
      retryDue = true
      retryWhenFree()
    }
  }

  private fun retryWhenFree() {
    if (retryDue && foreground && !_state.value.editingConnection) retry()
  }

  private fun reconnect(saved: Link?) {
    val did = store.deviceId
    if (saved == null || did == null && saved !is Link.Hub) {
      _state.update { it.copy(unreached = null) }
      return
    }
    launchSafely(failed = { reason -> if (stillSaved(saved)) unreached(reason, did) }) {
      val link = (saved as? Link.Hub)?.let { followPublicUrl(it.hub) } ?: saved
      val devices = listed(link)
      if (!stillSaved(link)) return@launchSafely
      retryWait?.cancel()
      retries = 0
      val current = _state.value
      val alert = current.alert
      val wanted = alert?.tap?.robot?.let { id -> devices.find { it.did == id } }
      val device = wanted ?: devices.find { it.did == did }
      _state.update { it.copy(link = link, devices = devices, unreached = null) }
      if (device == null) {
        _state.update {
          it.copy(editingConnection = true, candidate = it.candidate ?: Candidate(link, devices))
        }
      } else {
        val named = alert?.copy(robotName = wanted?.label ?: alert.robotName)
        select(device, named, Candidate(link, devices))
        val id = named?.tap?.alert
        if (link is Link.Hub && id != null && named.found == AlertFound.OUT_OF_REACH) {
          readAlert(link.hub, id, named)
        }
      }
      if (link is Link.Hub) uploadCurrentMapsRoomNames(link.hub, devices)
    }
  }

  private fun stillSaved(link: Link) =
      when (val now = saved()) {
        is Link.Hub -> link is Link.Hub && now.hub.token == link.hub.token
        else -> now == link
      }

  private suspend fun listed(link: Link) =
      withContext(io) { remote.devices(link) }.also { store.rememberRobots(it) }

  private suspend fun followPublicUrl(hub: HubLink): Link.Hub {
    val url =
        try {
          withContext(io) { remote.publicUrl(hub) }
        } catch (e: BumperException) {
          if (e.reason == Reason.Unauthorized || e.reason is Reason.Unreachable) throw e
          return Link.Hub(hub)
        }
    if (url == hub.url || !HubUrls.isPublicOf(url, store.lanUrl)) return Link.Hub(hub)
    val moved = hub.copy(url = url)
    store.hub = moved
    return Link.Hub(moved)
  }

  private suspend fun uploadCurrentMapsRoomNames(hub: HubLink, devices: List<Device>) {
    val named = devices.filter { it.kind == Device.ECOVACS && it.can(Device.ROOMS) }
    val kept = store.keptRoomNames()
    if (named.isEmpty() || kept.isEmpty()) return
    named.forEach { robot ->
      try {
        val mid = withContext(io) { remote.currentMap(hub, robot.did) } ?: return@forEach
        val names = kept[mid] ?: return@forEach
        withContext(io) { remote.uploadRoomNames(hub, robot.did, mid, names) }
        store.forgetRoomNames(mid)
      } catch (e: BumperException) {
        if (e.reason == Reason.Unauthorized) throw e
      }
    }
  }

  /** Lists the robots of a Bumper `server`; it is saved only once one of them is selected. */
  fun connect(server: Server) = launchSafely {
    _state.update { it.copy(connecting = true, candidate = null) }
    val link = Link.Bumper(server)
    val devices = withContext(io) { remote.devices(link) }
    _state.update { it.copy(candidate = Candidate(link, devices), connecting = false) }
  }

  fun pair(login: LanLogin, phone: String) = launchSafely {
    _state.update { it.copy(connecting = true, candidate = null) }
    val pairing = withContext(io) { remote.pair(login, phone) }
    _state.update { it.copy(loginsUsed = it.loginsUsed + 1) }
    if (!HubUrls.isPublicOf(pairing.publicUrl, login.url)) {
      try {
        withContext(io) { remote.revoke(login, pairing.phoneId) }
      } catch (_: BumperException) {}
      throw BumperException(Reason.BadResponse("public_url outside the LAN address's domain"))
    }
    val hub = HubLink(pairing.publicUrl, pairing.token)
    store.hub = hub
    store.phoneId = pairing.phoneId
    store.lanUrl = login.url
    store.server = null
    store.deviceId = null
    val link = Link.Hub(hub)
    robotJob?.cancel()
    robotJob = null
    poller = null
    robot = null
    retryWait?.cancel()
    retries = 0
    _state.update {
      UiState(
          link = link,
          editingConnection = it.editingConnection,
          connecting = true,
          lanUrl = login.url,
          loginsUsed = it.loginsUsed,
          message = it.message,
      )
    }
    val devices = listed(link)
    _state.update {
      it.copy(devices = devices, candidate = Candidate(link, devices), connecting = false)
    }
    uploadCurrentMapsRoomNames(hub, devices)
  }

  /** Lists the robots again, so the robot menu shows which are online now; nothing else changes. */
  fun refreshRobots() {
    val link = _state.value.link ?: return
    scope.launch {
      val devices =
          try {
            listed(link)
          } catch (e: BumperException) {
            unpaired(e.reason)
            return@launch
          } catch (_: IllegalArgumentException) {
            return@launch
          }
      _state.update { if (it.link == link && it.device != null) it.copy(devices = devices) else it }
    }
  }

  fun editConnection(editing: Boolean) {
    _state.update { it.copy(editingConnection = editing, candidate = null) }
    retryWhenFree()
  }

  fun openAlert(tap: AlertTap) {
    val current = _state.value
    val device = tap.robot?.let { id -> current.devices.find { it.did == id } }
    val unsaved = current.zonesSaving || current.zoneDraft?.changes?.isNotEmpty() == true
    val switching = device != null && device.did != current.device?.did
    val kept = switching && unsaved
    val hub = (current.link as? Link.Hub)?.hub
    val id = tap.alert
    val alert =
        AlertUi(
            tap,
            device?.label ?: tap.robot?.let(store::robotName),
            if (id != null && hub != null) AlertFound.LOADING else AlertFound.NONE,
            ++taps,
            kept = kept,
        )
    if (switching && !kept) {
      select(device, alert)
    } else {
      _state.update { it.copy(alert = alert, alertTab = tabFor(alert, it.device) ?: it.alertTab) }
    }
    if (id != null) loadPicture(id, alert.opened)
    if (id != null && hub != null) readAlert(hub, id, alert)
  }

  private fun loadPicture(id: String, opened: Int) {
    scope.launch {
      val picture =
          withContext(io) { runCatching { store.keptPicture(id) }.getOrNull() } ?: return@launch
      _state.update { s ->
        val shown = s.alert?.takeIf { it.opened == opened } ?: return@update s
        s.copy(alert = shown.copy(picture = picture.asImageBitmap()))
      }
    }
  }

  fun dismissAlert() = _state.update { it.copy(alert = null) }

  fun alertTabOpened() = _state.update { it.copy(alertTab = null) }

  private fun tabFor(alert: AlertUi, device: Device?): AlertTab? =
      when {
        alert.kept || device == null || device.did != alert.tap.robot -> null
        alert.tap.alert != null && device.can(Device.MAP) -> AlertTab.MAP
        else -> AlertTab.HOME
      }

  private fun readAlert(hub: HubLink, id: String, alert: AlertUi) {
    scope.launch {
      val (found, spot) =
          try {
            val snapshot = withContext(io) { remote.alert(hub, id) }
            if (snapshot.positions.robot == null || snapshot.robot != alert.tap.robot) {
              AlertFound.NO_POSITION to null
            } else {
              AlertFound.SHOWN to snapshot
            }
          } catch (e: CancellationException) {
            throw e
          } catch (e: BumperException) {
            val away = e.reason is Reason.Unreachable || e.reason is Reason.Throttled
            (if (away) AlertFound.OUT_OF_REACH else AlertFound.NO_POSITION) to null
          } catch (_: RuntimeException) {
            AlertFound.NO_POSITION to null
          }
      _state.update { s ->
        val shown = s.alert?.takeIf { it.opened == alert.opened } ?: return@update s
        s.copy(alert = shown.copy(found = found, spot = spot))
      }
    }
  }

  fun select(device: Device) =
      select(device, _state.value.alert?.takeIf { it.tap.robot == device.did }?.copy(kept = false))

  private fun select(device: Device, alert: AlertUi?, reached: Candidate? = null) {
    val current = _state.value
    val chosen = reached ?: current.candidate ?: Candidate(current.link ?: return, current.devices)
    val link = chosen.link
    val devices = chosen.devices
    val editing = reached != null && current.editingConnection
    when (link) {
      is Link.Bumper -> {
        store.server = link.server
        store.hub = null
      }
      is Link.Hub -> store.server = null
    }
    store.deviceId = device.did
    robotJob?.cancel()
    robotJob = SupervisorJob(scope.coroutineContext[Job])
    robot = remote.robot(link, device)
    switching = emptyMap()
    _state.update {
      UiState(
          link = link,
          devices = devices,
          device = device,
          lanUrl = it.lanUrl,
          message = it.message,
          alert = alert,
          alertTab = alert?.let { a -> tabFor(a, device) },
          editingConnection = editing,
          candidate = it.candidate.takeIf { editing },
      )
    }
    restartPolling()
    launchForRobot { loadOverview() }
  }

  fun setForeground(value: Boolean) {
    foreground = value
    if (value) retryWhenFree()
    restartPolling()
  }

  private fun restartPolling() {
    poller?.cancel()
    val robot = robot ?: return
    val robotJob = robotJob ?: return
    if (!foreground) return
    poller =
        scope.launch(robotJob) {
          while (isActive) {
            try {
              val status = robot.status()
              _state.update { it.copy(status = status, statusError = null) }
              val mid = _state.value.map?.map?.mid
              if (mid != null && status.activity.busy) {
                val positions = robot.positions(mid)
                updateMapIfStillShowing(mid) { it.withPositions(positions) }
                newTrace(robot, mid)?.let { trace ->
                  updateMapIfStillShowing(mid) { it.withTrail(it.trail.with(trace)) }
                }
              }
            } catch (e: BumperException) {
              if (unpaired(e.reason) || !stillRunning()) return@launch
              _state.update { it.copy(statusError = e.reason) }
            }
            delay(POLL_MILLIS)
          }
        }
  }

  private suspend fun loadOverview() {
    val generation = ++overviewGeneration
    val overview = robot?.overview() ?: return
    if (generation != overviewGeneration) return
    _state.update { it.copy(overview = overview.withSwitches(switching)) }
  }

  private fun Overview.withSwitches(on: Map<String, Boolean>) =
      copy(schedules = schedules.map { s -> on[s.sid]?.let { s.copy(enabled = it) } ?: s })

  private fun showSwitch(sid: String, on: Boolean) = _state.update { s ->
    s.copy(overview = s.overview?.withSwitches(mapOf(sid to on)))
  }

  fun refreshOverview() = launchForRobot { loadOverview() }

  fun loadMap(force: Boolean = false) {
    val current = _state.value
    if (current.mapLoading || (!force && (current.map != null || current.mapEmpty))) return
    val robot = robot ?: return
    _state.update { it.copy(mapLoading = true, mapError = null) }
    launchForRobot {
      try {
        val map = robot.map()
        val ui = map?.let { render(it) }
        _state.update {
          it.copy(map = ui, mapEmpty = ui == null, roomNames = map?.names.orEmpty())
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: BumperException) {
        if (!unpaired(e.reason) && stillRunning()) mapFailed(e.reason)
      } catch (e: RuntimeException) {
        if (stillRunning()) mapFailed(BumperException.Reason.BadResponse(e.toString()))
      } finally {
        if (stillRunning()) _state.update { it.copy(mapLoading = false) }
      }
    }
  }

  private fun mapFailed(reason: BumperException.Reason) = _state.update {
    if (it.map != null) it.copy(message = Message.Failure(reason)) else it.copy(mapError = reason)
  }

  fun renameRoom(mssid: String, name: String) {
    val mid = _state.value.map?.map?.mid ?: return
    val robot = robot ?: return
    launchForRobot {
      robot.renameRoom(mid, mssid, name)
      _state.update { s ->
        val names =
            if (name.isBlank()) s.roomNames - mssid else s.roomNames + (mssid to name.trim())
        val ui = s.map?.takeIf { it.map.mid == mid }
        s.copy(
            roomNames = if (ui == null) s.roomNames else names,
            map = ui?.let { MapUi(it.map.withNames(names), it.frame, it.image) } ?: s.map,
        )
      }
    }
  }

  fun cleanAll() = command(R.string.done_started) { cleanAll() }

  fun cleanRooms(mssids: Set<String>) = command(R.string.done_started) { cleanRooms(mssids) }

  fun cleanZone(a: PointMm, b: PointMm) = command(R.string.done_started) { cleanZone(a, b) }

  fun pause() = command { pause() }

  fun resume() = command { resume() }

  fun stop() = command { stop() }

  fun returnToDock() = command { returnToDock() }

  fun locate() = command(R.string.done_locate) { locate() }

  fun editZones(draft: ZoneDraft?) = _state.update { it.copy(zoneDraft = draft) }

  /** Writes `draft` to its map, then shows the zones the robot reads back, whatever failed. */
  fun saveZones(draft: ZoneDraft) {
    val robot = robot ?: return
    val current = _state.value
    if (current.zonesSaving || current.mapLoading) return
    _state.update { it.copy(zonesSaving = true) }
    launchForRobot {
      var outcome: Message? = null
      val mapChanged = Message.ZonesNotSaved(R.string.error_map_changed)
      try {
        val failure =
            try {
              robot.saveZones(draft)?.let { Message.ZonesNotSaved(it.text) }
            } catch (e: BumperException) {
              if (unpaired(e.reason)) return@launchForRobot
              Message.Failure(e.reason)
            }
        if (failure != mapChanged) readBackZones(robot, draft.mid)
        outcome = failure ?: Message.Done(R.string.done_zones_saved)
      } finally {
        if (shows(robot)) {
          _state.update {
            it.copy(zonesSaving = false, zoneDraft = null, message = outcome ?: it.message)
          }
        }
      }
      if (outcome == mapChanged && shows(robot)) loadMap(force = true)
    }
  }

  private val ZonesFailure.text: Int
    get() =
        when (this) {
          ZonesFailure.MAP_CHANGED -> R.string.error_map_changed
          ZonesFailure.ZONES_CHANGED -> R.string.error_zones_changed
          ZonesFailure.NOT_STORED -> R.string.error_zone_not_stored
          ZonesFailure.UNKNOWN -> R.string.error_zones_unknown
        }

  private suspend fun readBackZones(robot: CleaningRobot, mid: String) {
    try {
      val read = robot.zones(mid)
      updateMapIfStillShowing(mid) { it.withZones(read.zones, read.etag) }
    } catch (e: BumperException) {
      if (unpaired(e.reason) || !stillRunning()) return
      _state.update { s ->
        if (s.map?.map?.mid != mid) s else s.copy(map = null, mapError = e.reason)
      }
    }
  }

  private suspend fun newTrace(robot: CleaningRobot, mid: String): Trace? {
    val trail = _state.value.map?.map?.takeIf { it.mid == mid }?.trail ?: return null
    return try {
      robot.trace(trail)
    } catch (e: BumperException) {
      if (e.reason == Reason.Unauthorized) throw e
      null
    }
  }

  private fun updateMapIfStillShowing(mid: String, change: (RobotMap) -> RobotMap) =
      _state.update { s ->
        val ui = s.map?.takeIf { it.map.mid == mid } ?: return@update s
        s.copy(map = MapUi(change(ui.map), ui.frame, ui.image))
      }

  fun setSuction(value: Suction) = setting({ copy(suction = value) }) { setSuction(value) }

  fun setWater(value: Water) = setting({ copy(water = value) }) { setWater(value) }

  fun setMode(value: CleanMode) = setting({ copy(mode = value) }) { setMode(value) }

  fun setPasses(value: Int) = setting({ copy(passes = value) }) { setPasses(value) }

  fun setDnd(value: Dnd) = setting({ copy(dnd = value) }) { setDnd(value) }

  fun setVolume(value: Int) = setting({ copy(volume = value) }) { setVolume(value) }

  fun setContinuousCleaning(on: Boolean) =
      setting({ copy(continuousCleaning = on) }) { setContinuousCleaning(on) }

  fun setAdvancedMode(on: Boolean) = setting({ copy(advancedMode = on) }) { setAdvancedMode(on) }

  fun setTrueDetect(on: Boolean) = setting({ copy(trueDetect = on) }) { setTrueDetect(on) }

  fun setAutoEmpty(on: Boolean) = setting({ copy(autoEmpty = on) }) { setAutoEmpty(on) }

  fun setDoubleClean(on: Boolean) = setting({ copy(doubleClean = on) }) { setDoubleClean(on) }

  fun resetConsumable(type: ConsumableType) = launchForRobot {
    robot?.resetConsumable(type) ?: return@launchForRobot
    loadOverview()
  }

  /** Adds or changes a schedule; `onSaved` runs only when the robot took it. */
  fun saveSchedule(original: Schedule, edited: Schedule, onSaved: () -> Unit = {}) =
      scheduleWrite(original.sid, onEnd = { if (it) onSaved() }) {
        if (original.sid.isEmpty()) addSchedule(edited) else editSchedule(original, edited)
      }

  /** Turns a schedule on or off, showing the change before the robot confirms it. */
  fun switchSchedule(schedule: Schedule, on: Boolean) {
    val sid = schedule.sid
    if (sid.isEmpty()) return
    scheduleWrite(
        sid,
        onStart = {
          switching = switching + (sid to on)
          showSwitch(sid, on)
        },
        onEnd = { written ->
          switching = switching - sid
          if (!written) showSwitch(sid, schedule.enabled)
        },
    ) {
      editSchedule(schedule, schedule.copy(enabled = on))
    }
  }

  fun deleteSchedule(sid: String, onDeleted: () -> Unit = {}) {
    if (sid.isEmpty()) return
    scheduleWrite(sid, onEnd = { if (it) onDeleted() }) { deleteSchedule(sid) }
  }

  private fun scheduleWrite(
      sid: String,
      onStart: () -> Unit = {},
      onEnd: (written: Boolean) -> Unit,
      write: suspend CleaningRobot.() -> Unit,
  ) {
    val robot = robot ?: return
    if (sid in _state.value.schedulesSaving) return
    _state.update { it.copy(schedulesSaving = it.schedulesSaving + sid) }
    onStart()
    launchForRobot {
      var written = false
      try {
        robot.write()
        written = true
      } catch (e: BumperException) {
        if (!unpaired(e.reason) && stillRunning()) fail(e.reason)
      } finally {
        if (shows(robot)) {
          onEnd(written)
          _state.update { it.copy(schedulesSaving = it.schedulesSaving - sid) }
        }
      }
      if (!shows(robot)) return@launchForRobot
      try {
        loadOverview()
      } catch (e: BumperException) {
        unpaired(e.reason)
      }
    }
  }

  fun listPhones(login: LanLogin) = launchSafely {
    _state.update { it.copy(phonesLoading = true) }
    try {
      val phones = withContext(io) { remote.phones(login) }
      store.lanUrl = login.url
      _state.update {
        it.copy(
            phones = Phones(phones, login, store.phoneId),
            lanUrl = login.url,
            loginsUsed = it.loginsUsed + 1,
        )
      }
    } finally {
      _state.update { it.copy(phonesLoading = false) }
    }
  }

  fun revokePhone(id: String) {
    val login = _state.value.phones?.login ?: return
    launchSafely {
      withContext(io) { remote.revoke(login, id) }
      _state.update { it.copy(message = Message.Done(R.string.done_phone_revoked)) }
      listPhones(login)
    }
  }

  fun closePhones() = _state.update { it.copy(phones = null) }

  fun messageShown() = _state.update { it.copy(message = null) }

  fun gestureDropped() = _state.update { it.copy(message = Message.MapChangedMidGesture) }

  private fun setting(change: Settings.() -> Settings, block: suspend CleaningRobot.() -> Unit) {
    val robot = robot ?: return
    launchForRobot {
      robot.block()
      _state.update { s ->
        s.copy(overview = s.overview?.let { it.copy(settings = it.settings.change()) })
      }
    }
  }

  private fun command(@StringRes done: Int? = null, block: suspend CleaningRobot.() -> Unit) {
    val robot = robot ?: return
    launchForRobot {
      robot.block()
      if (done != null) _state.update { it.copy(message = Message.Done(done)) }
      val status =
          try {
            robot.status()
          } catch (e: BumperException) {
            unpaired(e.reason)
            return@launchForRobot
          }
      _state.update { it.copy(status = status, statusError = null) }
    }
  }

  private fun launchForRobot(block: suspend () -> Unit) {
    val job = robotJob ?: return
    launchSafely(job, block = block)
  }

  private fun launchSafely(
      context: CoroutineContext = EmptyCoroutineContext,
      failed: (Reason) -> Unit = ::fail,
      block: suspend () -> Unit,
  ) =
      scope.launch(context) {
        try {
          block()
        } catch (e: BumperException) {
          if (!unpaired(e.reason) && stillRunning()) failed(e.reason)
        } catch (e: IllegalArgumentException) {
          if (stillRunning()) failed(Reason.BadResponse(e.message.orEmpty()))
        }
      }

  private suspend fun stillRunning() = currentCoroutineContext().isActive

  private fun shows(robot: CleaningRobot) = this.robot === robot

  private fun unpaired(reason: Reason): Boolean {
    if (reason != Reason.Unauthorized || _state.value.link !is Link.Hub) return false
    store.hub = null
    store.deviceId = null
    robotJob?.cancel()
    robotJob = null
    poller = null
    robot = null
    _state.update {
      UiState(lanUrl = it.lanUrl, message = Message.Done(R.string.pairing_lost))
    }
    return true
  }

  private fun fail(reason: BumperException.Reason) = _state.update {
    it.copy(connecting = false, message = Message.Failure(reason))
  }

  private fun unreached(reason: Reason, did: String?) {
    if (reason == Reason.Unauthorized) {
      _state.update { it.copy(unreached = null, message = Message.Failure(reason)) }
      return
    }
    val robot = did?.let(store::robotName)
    _state.update { it.copy(unreached = Unreached(robot, reason, trying = false)) }
    waitToRetry()
  }

  private companion object {
    const val POLL_MILLIS = 3_000L
    val RETRY_SECONDS = longArrayOf(10, 20, 40, 80, 160, 300)
  }
}
