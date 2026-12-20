package com.velo.bumperapp.map

/** A point on the robot's map, in millimetres. */
data class PointMm(val x: Int, val y: Int)

/** A room of the map; `mssid` is the id the robot cleans it by. */
data class Room(val mssid: String, val polygon: List<PointMm>, val center: PointMm)

/** A no-go zone (virtual wall area) of the map. */
data class NoGoZone(val mssid: String, val polygon: List<PointMm>)

/** Where the robot and its dock are; null when the robot does not know. */
data class Positions(val robot: PointMm?, val dock: PointMm?)

/** The robot's current map: the floor grid, rooms, no-go zones and positions. */
class RobotMap(
    val mid: String,
    val grid: MapGrid,
    val rooms: List<Room>,
    val zones: List<NoGoZone>,
    val positions: Positions,
) {
  fun withPositions(positions: Positions) = RobotMap(mid, grid, rooms, zones, positions)

  fun withZones(zones: List<NoGoZone>) = RobotMap(mid, grid, rooms, zones, positions)
}
