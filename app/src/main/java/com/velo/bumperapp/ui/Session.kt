package com.velo.bumperapp.ui

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.map.MapFrame
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.ZoneChange
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.model.Settings
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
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

/** A server just connected to, not saved until one of its robots is selected. */
data class Candidate(val server: Server, val devices: List<Device>)

/** Everything the screens show. */
data class UiState(
    val server: Server? = null,
    val devices: List<Device> = emptyList(),
    val candidate: Candidate? = null,
    val device: Device? = null,
    val editingConnection: Boolean = false,
    val connecting: Boolean = false,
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
    val message: Message? = null,
)

/** What the session keeps between launches. */
interface SessionStore {
  var server: Server?
  var deviceId: String?

  fun roomNames(mid: String): Map<String, String>

  fun renameRoom(mid: String, mssid: String, name: String)
}

/**
 * The connection to the chosen robot. Work for a robot (polling, the map, commands) runs under a
 * job that selecting another robot cancels; status is polled only while in the foreground.
 */
class Session(
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    private val store: SessionStore,
    private val devices: (Server) -> List<Device>,
    private val robotFor: (Server, Device) -> Robot,
    private val render: suspend (RobotMap) -> MapUi?,
) {
  private val _state = MutableStateFlow(UiState(server = store.server))
  val state: StateFlow<UiState> = _state.asStateFlow()

  private var robot: Robot? = null
  private var robotJob: Job? = null
  private var poller: Job? = null
  private var foreground = false
  private var overviewGeneration = 0
  private var zoneSaves = 0
  private var switching = emptyMap<String, Boolean>()

  /** Reconnects to the saved server and robot, if any. */
  fun start() {
    val server = store.server ?: return
    val did = store.deviceId ?: return
    launchSafely {
      _state.update { it.copy(connecting = true) }
      val devices = withContext(io) { devices(server) }
      val device = devices.find { it.did == did }
      _state.update { it.copy(devices = devices, connecting = false) }
      if (device == null) _state.update { it.copy(editingConnection = true) } else select(device)
    }
  }

  /** Lists the robots of `server`; it is saved only once one of them is selected. */
  fun connect(server: Server) = launchSafely {
    _state.update { it.copy(connecting = true, candidate = null) }
    val devices = withContext(io) { devices(server) }
    _state.update { it.copy(candidate = Candidate(server, devices), connecting = false) }
  }

  fun editConnection(editing: Boolean) = _state.update {
    it.copy(editingConnection = editing, candidate = null)
  }

  fun select(device: Device) {
    val current = _state.value
    val server = current.candidate?.server ?: current.server ?: return
    val devices = current.candidate?.devices ?: current.devices
    store.server = server
    store.deviceId = device.did
    robotJob?.cancel()
    robotJob = SupervisorJob(scope.coroutineContext[Job])
    robot = robotFor(server, device)
    _state.update {
      UiState(server = server, devices = devices, device = device, message = it.message)
    }
    restartPolling()
    launchForRobot { loadOverview() }
  }

  fun setForeground(value: Boolean) {
    foreground = value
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
              }
            } catch (e: BumperException) {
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
    val saves = zoneSaves
    launchForRobot {
      try {
        val map = robot.map()
        val ui = map?.let { render(it) }
        val names = map?.let { store.roomNames(it.mid) }.orEmpty()
        if (saves != zoneSaves) return@launchForRobot
        _state.update { it.copy(map = ui, mapEmpty = ui == null, roomNames = names) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: BumperException) {
        mapFailed(e.reason)
      } catch (e: RuntimeException) {
        mapFailed(BumperException.Reason.BadResponse(e.toString()))
      } finally {
        if (currentCoroutineContext().isActive) _state.update { it.copy(mapLoading = false) }
      }
    }
  }

  private fun mapFailed(reason: BumperException.Reason) = _state.update {
    if (it.map != null) it.copy(message = Message.Failure(reason)) else it.copy(mapError = reason)
  }

  fun renameRoom(mssid: String, name: String) {
    val mid = _state.value.map?.map?.mid ?: return
    store.renameRoom(mid, mssid, name)
    val names = store.roomNames(mid)
    _state.update { it.copy(roomNames = names) }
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
    zoneSaves++
    _state.update { it.copy(zonesSaving = true) }
    launchForRobot {
      var outcome: Message? = null
      val mapChanged = Message.ZonesNotSaved(R.string.error_map_changed)
      try {
        val failure =
            try {
              robot.write(draft)
            } catch (e: BumperException) {
              Message.Failure(e.reason)
            }
        if (failure != mapChanged) readBackZones(robot, draft.mid)
        outcome = failure ?: Message.Done(R.string.done_zones_saved)
      } finally {
        _state.update {
          it.copy(zonesSaving = false, zoneDraft = null, message = outcome ?: it.message)
        }
      }
      if (outcome == mapChanged) loadMap(force = true)
    }
  }

  private suspend fun Robot.write(draft: ZoneDraft): Message.ZonesNotSaved? {
    if (mapInUseId() != draft.mid) return Message.ZonesNotSaved(R.string.error_map_changed)
    val changes = draft.changes
    val onRobot = zones(draft.mid)
    if (!changes.all { it.isStillOn(onRobot) }) {
      return Message.ZonesNotSaved(R.string.error_zones_changed)
    }
    for (change in changes) {
      try {
        write(draft.mid, change)?.let {
          return Message.ZonesNotSaved(it)
        }
      } catch (e: BumperException) {
        if (!e.reason.leavesWriteUnknown()) throw e
        return Message.ZonesNotSaved(R.string.error_zones_unknown)
      }
    }
    return null
  }

  private fun Reason.leavesWriteUnknown() =
      this is Reason.Unreachable || this is Reason.Robot && TIMEOUT.containsMatchIn(detail)

  private suspend fun readBackZones(robot: Robot, mid: String) {
    try {
      val zones = robot.zones(mid)
      updateMapIfStillShowing(mid) { it.withZones(zones) }
    } catch (e: BumperException) {
      _state.update { s ->
        if (s.map?.map?.mid != mid) s else s.copy(map = null, mapError = e.reason)
      }
    }
  }

  private suspend fun Robot.write(mid: String, change: ZoneChange): Int? {
    when (change) {
      is ZoneChange.Add -> addNoGoZone(mid, change.rect)
      is ZoneChange.Delete -> deleteNoGoZone(mid, change.mssid)
      is ZoneChange.Replace -> {
        val mssid = addNoGoZone(mid, change.rect)
        val zones = zones(mid)
        val stored = zones.any {
          (mssid == null || it.mssid == mssid) && MmRect.of(it.polygon) == change.rect
        }
        if (!stored) return R.string.error_zone_not_stored
        if (!change.isStillOn(zones)) return R.string.error_zones_changed
        deleteNoGoZone(mid, change.mssid)
      }
    }
    return null
  }

  private fun updateMapIfStillShowing(mid: String, change: (RobotMap) -> RobotMap) =
      _state.update { s ->
        val ui = s.map?.takeIf { it.map.mid == mid } ?: return@update s
        s.copy(map = MapUi(change(ui.map), ui.frame, ui.image))
      }

  fun setSuction(value: Suction) = setting({ copy(suction = value) }) { setSuction(value) }

  fun setWater(value: Water) = setting({ copy(water = value) }) { setWater(value) }

  fun setPasses(value: Int) = setting({ copy(passes = value) }) { setPasses(value) }

  fun setDnd(value: Dnd) = setting({ copy(dnd = value) }) { setDnd(value) }

  fun setVolume(value: Int) = setting({ copy(volume = value) }) { setVolume(value) }

  fun setContinuousCleaning(on: Boolean) =
      setting({ copy(continuousCleaning = on) }) { setContinuousCleaning(on) }

  fun setAdvancedMode(on: Boolean) = setting({ copy(advancedMode = on) }) { setAdvancedMode(on) }

  fun setTrueDetect(on: Boolean) = setting({ copy(trueDetect = on) }) { setTrueDetect(on) }

  fun setAutoEmpty(on: Boolean) = setting({ copy(autoEmpty = on) }) { setAutoEmpty(on) }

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
      write: suspend Robot.() -> Unit,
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
        fail(e.reason)
      } finally {
        onEnd(written)
        _state.update { it.copy(schedulesSaving = it.schedulesSaving - sid) }
      }
      try {
        loadOverview()
      } catch (_: BumperException) {}
    }
  }

  fun messageShown() = _state.update { it.copy(message = null) }

  fun gestureDropped() = _state.update { it.copy(message = Message.MapChangedMidGesture) }

  private fun setting(change: Settings.() -> Settings, block: suspend Robot.() -> Unit) {
    val robot = robot ?: return
    launchForRobot {
      robot.block()
      _state.update { s ->
        s.copy(overview = s.overview?.let { it.copy(settings = it.settings.change()) })
      }
    }
  }

  private fun command(@StringRes done: Int? = null, block: suspend Robot.() -> Unit) {
    val robot = robot ?: return
    launchForRobot {
      robot.block()
      if (done != null) _state.update { it.copy(message = Message.Done(done)) }
      val status =
          try {
            robot.status()
          } catch (_: BumperException) {
            return@launchForRobot
          }
      _state.update { it.copy(status = status, statusError = null) }
    }
  }

  private fun launchForRobot(block: suspend () -> Unit) {
    val job = robotJob ?: return
    launchSafely(job, block)
  }

  private fun launchSafely(
      context: CoroutineContext = EmptyCoroutineContext,
      block: suspend () -> Unit,
  ) =
      scope.launch(context) {
        try {
          block()
        } catch (e: BumperException) {
          fail(e.reason)
        } catch (e: IllegalArgumentException) {
          fail(BumperException.Reason.BadResponse(e.message.orEmpty()))
        }
      }

  private fun fail(reason: BumperException.Reason) = _state.update {
    it.copy(connecting = false, message = Message.Failure(reason))
  }

  private companion object {
    const val POLL_MILLIS = 3_000L
    val TIMEOUT = Regex("time[d ]?\\s*out", RegexOption.IGNORE_CASE)
  }
}
