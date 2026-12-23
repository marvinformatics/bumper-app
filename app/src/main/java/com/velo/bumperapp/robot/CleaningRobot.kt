package com.velo.bumperapp.robot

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

/** Why saving no-go zones stopped before every change was written. */
enum class ZonesFailure {
  MAP_CHANGED,
  ZONES_CHANGED,
  NOT_STORED,
  UNKNOWN,
}

/** The no-go zones of a map, with the `etag` a hub needs to replace them; Bumper has none. */
data class ZoneList(val zones: List<NoGoZone>, val etag: String? = null)

/** One robot, through the hub or straight through Bumper; calls fail with `BumperException`. */
interface CleaningRobot {
  val device: Device

  suspend fun status(): Status

  suspend fun overview(): Overview

  suspend fun map(): RobotMap?

  suspend fun positions(mid: String): Positions

  suspend fun trace(trail: Trail): Trace? = null

  suspend fun zones(mid: String): ZoneList

  suspend fun saveZones(draft: ZoneDraft): ZonesFailure?

  suspend fun renameRoom(mid: String, room: String, name: String)

  suspend fun cleanAll()

  suspend fun cleanRooms(rooms: Collection<String>)

  suspend fun cleanZone(a: PointMm, b: PointMm)

  suspend fun pause()

  suspend fun resume()

  suspend fun stop()

  suspend fun returnToDock()

  suspend fun locate()

  suspend fun setSuction(suction: Suction)

  suspend fun setWater(water: Water)

  suspend fun setMode(mode: CleanMode)

  suspend fun setPasses(count: Int)

  suspend fun setDnd(dnd: Dnd)

  suspend fun setVolume(volume: Int)

  suspend fun setContinuousCleaning(on: Boolean)

  suspend fun setAdvancedMode(on: Boolean)

  suspend fun setTrueDetect(on: Boolean)

  suspend fun setAutoEmpty(on: Boolean)

  suspend fun setDoubleClean(on: Boolean)

  suspend fun resetConsumable(type: ConsumableType)

  suspend fun addSchedule(schedule: Schedule)

  suspend fun editSchedule(original: Schedule, edited: Schedule)

  suspend fun deleteSchedule(sid: String)
}
