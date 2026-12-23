package com.velo.bumperapp.map

/** A point on the robot's map, in millimetres. */
data class PointMm(val x: Int, val y: Int)

/** A room of the map, outlined by Bumper's `polygon` or the hub's cell rectangles in `area`. */
data class Room(
    val mssid: String,
    val polygon: List<PointMm>,
    val center: PointMm,
    val name: String? = null,
    val area: List<MmRect> = emptyList(),
) {
  fun contains(p: PointMm) =
      if (area.isEmpty()) Geometry.contains(polygon, p) else area.any { it.contains(p) }
}

/** A no-go zone (virtual wall area) of the map. */
data class NoGoZone(val mssid: String, val polygon: List<PointMm>)

/** Where the robot and its dock are; null when the robot does not know. */
data class Positions(val robot: PointMm?, val dock: PointMm?)

/** The robot's current map: the floor grid, rooms, no-go zones, positions and the path so far. */
class RobotMap(
    val mid: String,
    val grid: MapGrid,
    val rooms: List<Room>,
    val zones: List<NoGoZone>,
    val positions: Positions,
    val zonesEtag: String? = null,
    val trail: Trail = Trail(),
) {
  val names: Map<String, String>
    get() = rooms.mapNotNull { room -> room.name?.let { room.mssid to it } }.toMap()

  fun withPositions(positions: Positions) =
      RobotMap(mid, grid, rooms, zones, positions, zonesEtag, trail)

  fun withTrail(trail: Trail) = RobotMap(mid, grid, rooms, zones, positions, zonesEtag, trail)

  fun withZones(zones: List<NoGoZone>, etag: String? = zonesEtag) =
      RobotMap(mid, grid, rooms, zones, positions, etag, trail)

  fun withNames(names: Map<String, String>) =
      RobotMap(
          mid,
          grid,
          rooms.map { it.copy(name = names[it.mssid]) },
          zones,
          positions,
          zonesEtag,
          trail,
      )
}
