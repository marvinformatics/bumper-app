package com.velo.bumperapp.bumper

import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.ZoneChange
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import com.velo.bumperapp.robot.CleaningRobot
import com.velo.bumperapp.robot.ZoneList
import com.velo.bumperapp.robot.ZonesFailure

/** Room names this phone keeps for a Bumper map, which has none of its own. */
interface LocalRoomNames {
  fun roomNames(mid: String): Map<String, String>

  fun renameRoom(mid: String, mssid: String, name: String)
}

/** A robot reached straight through Bumper, kept until the hub takes over. */
class BumperRobot(private val robot: Robot, private val names: LocalRoomNames) : CleaningRobot {
  override val device = robot.device

  override suspend fun status() = robot.status()

  override suspend fun overview() = robot.overview()

  override suspend fun map() = robot.map()?.let { it.withNames(names.roomNames(it.mid)) }

  override suspend fun positions(mid: String) = robot.positions(mid)

  override suspend fun zones(mid: String) = ZoneList(robot.zones(mid))

  override suspend fun renameRoom(mid: String, room: String, name: String) =
      names.renameRoom(mid, room, name)

  override suspend fun saveZones(draft: ZoneDraft): ZonesFailure? {
    if (robot.mapInUseId() != draft.mid) return ZonesFailure.MAP_CHANGED
    val changes = draft.changes
    val onRobot = robot.zones(draft.mid)
    if (!changes.all { it.isStillOn(onRobot) }) return ZonesFailure.ZONES_CHANGED
    for (change in changes) {
      try {
        write(draft.mid, change)?.let {
          return it
        }
      } catch (e: BumperException) {
        if (!e.reason.leavesWriteUnknown()) throw e
        return ZonesFailure.UNKNOWN
      }
    }
    return null
  }

  private fun Reason.leavesWriteUnknown() =
      this is Reason.Unreachable ||
          this is Reason.Http && status >= 500 ||
          this is Reason.Robot && TIMEOUT.containsMatchIn(detail)

  private suspend fun write(mid: String, change: ZoneChange): ZonesFailure? {
    when (change) {
      is ZoneChange.Add -> robot.addNoGoZone(mid, change.rect)
      is ZoneChange.Delete -> robot.deleteNoGoZone(mid, change.mssid)
      is ZoneChange.Replace -> {
        val mssid = robot.addNoGoZone(mid, change.rect)
        val zones = robot.zones(mid)
        val stored = zones.any {
          (mssid == null || it.mssid == mssid) && MmRect.of(it.polygon) == change.rect
        }
        if (!stored) return ZonesFailure.NOT_STORED
        if (!change.isStillOn(zones)) return ZonesFailure.ZONES_CHANGED
        robot.deleteNoGoZone(mid, change.mssid)
      }
    }
    return null
  }

  override suspend fun cleanAll() {
    robot.cleanAll()
  }

  override suspend fun cleanRooms(rooms: Collection<String>) {
    robot.cleanRooms(rooms)
  }

  override suspend fun cleanZone(a: PointMm, b: PointMm) {
    robot.cleanZone(a, b)
  }

  override suspend fun pause() {
    robot.pause()
  }

  override suspend fun resume() {
    robot.resume()
  }

  override suspend fun stop() {
    robot.stop()
  }

  override suspend fun returnToDock() {
    robot.returnToDock()
  }

  override suspend fun locate() {
    robot.locate()
  }

  override suspend fun setSuction(suction: Suction) {
    robot.setSuction(suction)
  }

  override suspend fun setWater(water: Water) {
    robot.setWater(water)
  }

  override suspend fun setMode(mode: CleanMode): Unit = throw BumperException(Reason.Unsupported)

  override suspend fun setPasses(count: Int) {
    robot.setPasses(count)
  }

  override suspend fun setDnd(dnd: Dnd) {
    robot.setDnd(dnd)
  }

  override suspend fun setVolume(volume: Int) {
    robot.setVolume(volume)
  }

  override suspend fun setContinuousCleaning(on: Boolean) {
    robot.setContinuousCleaning(on)
  }

  override suspend fun setAdvancedMode(on: Boolean) {
    robot.setAdvancedMode(on)
  }

  override suspend fun setTrueDetect(on: Boolean) {
    robot.setTrueDetect(on)
  }

  override suspend fun setAutoEmpty(on: Boolean) {
    robot.setAutoEmpty(on)
  }

  override suspend fun setDoubleClean(on: Boolean): Unit = throw BumperException(Reason.Unsupported)

  override suspend fun resetConsumable(type: ConsumableType) {
    robot.resetConsumable(type)
  }

  override suspend fun addSchedule(schedule: Schedule) = robot.addSchedule(schedule)

  override suspend fun editSchedule(original: Schedule, edited: Schedule) =
      robot.editSchedule(original, edited)

  override suspend fun deleteSchedule(sid: String) {
    robot.deleteSchedule(sid)
  }

  private companion object {
    val TIMEOUT = Regex("time[d ]?\\s*out", RegexOption.IGNORE_CASE)
  }
}
