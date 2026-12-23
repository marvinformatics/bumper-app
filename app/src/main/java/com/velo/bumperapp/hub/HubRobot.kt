package com.velo.bumperapp.hub

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Trace
import com.velo.bumperapp.map.Trail
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import com.velo.bumperapp.robot.CleaningRobot
import com.velo.bumperapp.robot.ZoneList
import com.velo.bumperapp.robot.ZonesFailure
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One robot behind the hub, read only for the capabilities it lists. */
class HubRobot(
    private val client: HubClient,
    override val device: Device,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : CleaningRobot {
  private val id = device.did
  private val scheduleLock = Mutex()
  @Volatile private var scheduleWrites = 0
  @Volatile private var schedules: Pair<String, List<Schedule>>? = null

  private suspend fun call(block: HubApi.() -> JsonObject?): JsonObject =
      withContext(io) { client.call(block) }

  private suspend fun <T> parsed(block: suspend () -> T): T =
      try {
        block()
      } catch (e: IllegalArgumentException) {
        throw BumperException(Reason.BadResponse(e.message.orEmpty()), e)
      } catch (e: IllegalStateException) {
        throw BumperException(Reason.BadResponse(e.message.orEmpty()), e)
      }

  override suspend fun status(): Status = parsed { HubJson.status(call { status(id) }) }

  override suspend fun overview(): Overview = parsed {
    coroutineScope {
      val settings = async { call { settings(id) } }
      val consumables =
          if (device.can(Device.CONSUMABLES)) async { call { consumables(id) } } else null
      val writesBefore = scheduleWrites
      val schedules = if (device.can(Device.SCHEDULES)) async { call { schedules(id) } } else null
      val read = settings.await()
      val used = consumables?.await()
      val listed =
          schedules?.await()?.let { json ->
            HubJson.schedules(json).also {
              val etag = json.need("etag")
              scheduleLock.withLock {
                if (scheduleWrites == writesBefore) this@HubRobot.schedules = etag to it
              }
            }
          }
      Overview(
          settings = HubJson.settings(read, device.kind),
          consumables = used?.let(HubJson::consumables).orEmpty(),
          totals = used?.let(HubJson::totals),
          schedules = listed.orEmpty(),
          net = HubJson.net(read),
      )
    }
  }

  override suspend fun map(): RobotMap? {
    if (!device.can(Device.MAP)) return null
    return parsed {
      try {
        HubJson.map(call { map(id) })
      } catch (e: BumperException) {
        if (e.reason == Reason.NoMap) null else throw e
      }
    }
  }

  override suspend fun positions(mid: String): Positions = parsed {
    HubJson.positions(call { positions(id) })
  }

  override suspend fun trace(trail: Trail): Trace? {
    if (!device.can(Device.TRACE)) return null
    return parsed { HubJson.trace(call { trace(id, trail.points.size, trail.id) }) }
  }

  override suspend fun zones(mid: String): ZoneList = parsed { HubJson.zones(call { zones(id) }) }

  override suspend fun saveZones(draft: ZoneDraft): ZonesFailure? {
    val etag = draft.etag ?: return ZonesFailure.ZONES_CHANGED
    val zones =
        draft.zones.map { zone ->
          NoGoZone(zone.mssid.orEmpty(), if (zone.changed) zone.polygon else zone.original)
        }
    return try {
      call { putZones(id, HubJson.zonesRequest(etag, zones)) }
      null
    } catch (e: BumperException) {
      when (val reason = e.reason) {
        is Reason.Changed ->
            if (reason.detail == "map_changed") ZonesFailure.MAP_CHANGED
            else ZonesFailure.ZONES_CHANGED
        is Reason.Unreachable -> ZonesFailure.UNKNOWN
        is Reason.Robot ->
            if (reason.detail == "zone_not_stored") ZonesFailure.NOT_STORED else throw e
        else -> throw e
      }
    }
  }

  override suspend fun renameRoom(mid: String, room: String, name: String) {
    val request =
        JsonObject().apply {
          addProperty("map", mid)
          addProperty("name", name.trim())
        }
    call { nameRoom(id, room, request) }
  }

  private suspend fun clean(request: JsonObject) {
    call { clean(id, request) }
  }

  override suspend fun cleanAll() = clean(JsonObject().apply { addProperty("mode", "auto") })

  override suspend fun cleanRooms(rooms: Collection<String>) =
      clean(
          JsonObject().apply {
            addProperty("mode", "rooms")
            add("rooms", JsonArray().apply { rooms.forEach(::add) })
          }
      )

  override suspend fun cleanZone(a: PointMm, b: PointMm) =
      clean(
          JsonObject().apply {
            addProperty("mode", "area")
            add(
                "area_mm",
                JsonArray().apply {
                  listOf(a, b).forEach { p ->
                    add(
                        JsonArray().apply {
                          add(p.x)
                          add(p.y)
                        }
                    )
                  }
                },
            )
          }
      )

  private suspend fun control(action: String) {
    call { control(id, action) }
  }

  override suspend fun pause() = control("pause")

  override suspend fun resume() = control("resume")

  override suspend fun stop() = control("stop")

  override suspend fun returnToDock() = control("dock")

  override suspend fun locate() = control("locate")

  private suspend fun patch(change: JsonObject.() -> Unit) {
    call { patchSettings(id, JsonObject().apply(change)) }
  }

  private suspend fun switch(name: String, on: Boolean) = patch {
    add("switches", JsonObject().apply { addProperty(name, on) })
  }

  override suspend fun setSuction(suction: Suction) = patch {
    addProperty("fan", suction.name.lowercase())
  }

  override suspend fun setWater(water: Water) = patch {
    addProperty("water", water.name.lowercase())
  }

  override suspend fun setMode(mode: CleanMode) = patch {
    addProperty("mode", mode.name.lowercase())
  }

  override suspend fun setPasses(count: Int) = patch { addProperty("passes", count) }

  override suspend fun setDnd(dnd: Dnd) = patch {
    add(
        "dnd",
        JsonObject().apply {
          addProperty("enabled", dnd.enabled)
          addProperty("start", dnd.start.toString())
          addProperty("end", dnd.end.toString())
        },
    )
  }

  override suspend fun setVolume(volume: Int) = patch { addProperty("volume", volume) }

  override suspend fun setContinuousCleaning(on: Boolean) = switch("continuous_cleaning", on)

  override suspend fun setAdvancedMode(on: Boolean) = switch("advanced_mode", on)

  override suspend fun setTrueDetect(on: Boolean) = switch("true_detect", on)

  override suspend fun setAutoEmpty(on: Boolean) = switch("auto_empty", on)

  override suspend fun setDoubleClean(on: Boolean) = patch { addProperty("double_clean", on) }

  override suspend fun resetConsumable(type: ConsumableType) {
    call { resetConsumable(id, type.name.lowercase()) }
  }

  private suspend fun writeSchedules(change: (List<Schedule>) -> List<Schedule>) {
    scheduleLock.withLock {
      scheduleWrites++
      val (etag, listed) =
          schedules
              ?: parsed { call { schedules(id) }.let { it.need("etag") to HubJson.schedules(it) } }
      schedules = null
      val written = call { putSchedules(id, HubJson.schedulesRequest(etag, change(listed))) }
      schedules = parsed { written.need("etag") to HubJson.schedules(written) }
    }
  }

  override suspend fun addSchedule(schedule: Schedule) = writeSchedules { it + schedule }

  override suspend fun editSchedule(original: Schedule, edited: Schedule) =
      writeSchedules { listed ->
        if (listed.none { it.sid == original.sid }) throw BumperException(Reason.ScheduleGone)
        listed.map { if (it.sid == original.sid) edited.copy(sid = original.sid) else it }
      }

  override suspend fun deleteSchedule(sid: String) = writeSchedules { listed ->
    listed.filter { it.sid != sid }
  }
}
