package com.velo.bumperapp.push

import com.velo.bumperapp.map.MapColors
import com.velo.bumperapp.map.MapFrame
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import kotlin.math.hypot

/**
 * Where a robot was when the hub sent alert [id], read back from the hub; [robotAt] is when it was
 * there, in Unix seconds.
 */
data class AlertSnapshot(
    val id: String,
    val robot: String,
    val map: String?,
    val positions: Positions,
    val robotAt: Long? = null,
)

/** Where the robot is in words: its room's name, and its 1 m [square] counted from A1. */
data class AlertPlace(val room: String?, val square: String?) {
  val text: String?
    get() = listOfNotNull(room, square).joinToString(" · ").ifEmpty { null }
}

/** An ARGB image, row by row. */
class AlertImage(val width: Int, val height: Int, val pixels: IntArray)

/** The map about 4 × 4 m around the robot, with rooms, walls, the dock and a ringed marker. */
object AlertPicture {
  const val SPAN_CELLS = 80
  const val SCALE = 8
  const val BACKGROUND = 0xFFFFFFFF.toInt()
  const val HALO = 0xFFE15759.toInt()
  private const val WHITE = 0xFFFFFFFF.toInt()
  private const val ROOM_SHARE = 0.45f
  private const val SQUARE_MM = 1000

  fun render(map: RobotMap, robot: PointMm, dock: PointMm?): AlertImage {
    val frame = frameAround(robot)
    val cells = IntArray(SPAN_CELLS * SPAN_CELLS)
    for (y in 0 until SPAN_CELLS) {
      for (x in 0 until SPAN_CELLS) {
        cells[y * SPAN_CELLS + x] = cell(map, frame.rowMin + x, frame.colMax - y)
      }
    }
    val size = SPAN_CELLS * SCALE
    val pixels = IntArray(size * size) { cells[it / size / SCALE * SPAN_CELLS + it % size / SCALE] }
    val image = AlertImage(size, size, pixels)
    dock?.let { disc(image, frame, it, 1.4f, MapColors.DOCK) }
    disc(image, frame, robot, 5f, HALO, ring = 1.2f)
    disc(image, frame, robot, 2.7f, WHITE)
    disc(image, frame, robot, 2f, MapColors.ROBOT)
    return image
  }

  fun place(map: RobotMap, robot: PointMm): AlertPlace {
    val room = map.rooms.firstOrNull { it.contains(robot) }
    val corners = map.rooms.flatMap { r -> r.area.map { PointMm(it.left, it.bottom) } + r.polygon }
    val west = corners.minOfOrNull { it.x }
    val south = corners.minOfOrNull { it.y }
    val square =
        if (west == null || south == null) null
        else {
          val column = Math.floorDiv(robot.x - west, SQUARE_MM)
          val row = Math.floorDiv(robot.y - south, SQUARE_MM) + 1
          if (column in 0 until 26 && row >= 1) "${'A' + column}$row" else null
        }
    return AlertPlace(room?.name, square)
  }

  private fun frameAround(robot: PointMm): MapFrame {
    val half = SPAN_CELLS / 2
    val row = (MapGrid.ORIGIN + Math.floorDiv(robot.x, MapGrid.MM_PER_CELL) - half)
    val col = (MapGrid.ORIGIN + Math.floorDiv(robot.y, MapGrid.MM_PER_CELL) - half)
    val rowMin = row.coerceIn(0, MapGrid.SIZE - SPAN_CELLS)
    val colMin = col.coerceIn(0, MapGrid.SIZE - SPAN_CELLS)
    return MapFrame(rowMin, rowMin + SPAN_CELLS - 1, colMin, colMin + SPAN_CELLS - 1)
  }

  private fun cell(map: RobotMap, row: Int, col: Int): Int {
    val value = map.grid[row, col]
    if (value == MapGrid.EMPTY) return BACKGROUND
    val base = MapColors.CELLS.getOrElse(value) { MapColors.UNKNOWN_CELL }
    if (value != MapGrid.FLOOR && value != MapGrid.CARPET) return base
    val centre =
        PointMm(
            (row - MapGrid.ORIGIN) * MapGrid.MM_PER_CELL + MapGrid.MM_PER_CELL / 2,
            (col - MapGrid.ORIGIN) * MapGrid.MM_PER_CELL + MapGrid.MM_PER_CELL / 2,
        )
    val index = map.rooms.indexOfFirst { it.contains(centre) }
    return if (index < 0) base else blend(MapColors.room(map.rooms[index], index), base)
  }

  private fun blend(top: Int, base: Int): Int {
    fun channel(shift: Int): Int {
      val a = top shr shift and 0xFF
      val b = base shr shift and 0xFF
      return (a * ROOM_SHARE + b * (1 - ROOM_SHARE)).toInt() shl shift
    }
    return (0xFF shl 24) or channel(16) or channel(8) or channel(0)
  }

  private fun disc(
      image: AlertImage,
      frame: MapFrame,
      at: PointMm,
      radiusCells: Float,
      colour: Int,
      ring: Float? = null,
  ) {
    val centre = frame.toImage(at)
    val cx = centre.x * SCALE
    val cy = centre.y * SCALE
    val outer = radiusCells * SCALE
    val inner = ring?.let { outer - it * SCALE } ?: -1f
    for (y in
        (cy - outer).toInt().coerceAtLeast(0)..(cy + outer)
                .toInt()
                .coerceAtMost(image.height - 1)) {
      for (x in
          (cx - outer).toInt().coerceAtLeast(0)..(cx + outer)
                  .toInt()
                  .coerceAtMost(image.width - 1)) {
        val d = hypot(x + 0.5f - cx, y + 0.5f - cy)
        if (d <= outer && d >= inner) image.pixels[y * image.width + x] = colour
      }
    }
  }
}
