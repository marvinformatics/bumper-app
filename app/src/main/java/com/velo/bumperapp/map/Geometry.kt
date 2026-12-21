package com.velo.bumperapp.map

/** Parsing and hit-testing of the shapes the robot sends and accepts. */
object Geometry {
  private val NUMBER = Regex("-?\\d+")

  /** A room outline, sent as `"x,y;x,y;..."`. */
  fun parseRoom(text: String): List<PointMm> =
      text.split(";").mapNotNull { pair ->
        val xy = pair.split(",").mapNotNull { it.trim().toIntOrNull() }
        if (xy.size == 2) PointMm(xy[0], xy[1]) else null
      }

  /** A no-go zone, sent as `"[x1,y1,x2,y2,...]"`. */
  fun parseZone(text: String): List<PointMm> {
    val numbers = NUMBER.findAll(text).map { it.value.toInt() }.toList()
    require(numbers.size % 2 == 0) { "no-go zone has an odd number of coordinates: $text" }
    return numbers.chunked(2).map { PointMm(it[0], it[1]) }
  }

  fun parsePoint(text: String): PointMm? = parseRoom(text).singleOrNull()

  /** The `customArea` value for the rectangle with corners `a` and `b`. */
  fun customArea(a: PointMm, b: PointMm): String {
    val (x1, x2) = minOf(a.x, b.x) to maxOf(a.x, b.x)
    val (y1, y2) = minOf(a.y, b.y) to maxOf(a.y, b.y)
    return "$x1,$y1,$x2,$y2;"
  }

  /** The no-go zone value for the rectangle with corners `a` and `b`. */
  fun zoneRectangle(a: PointMm, b: PointMm): String {
    val (x1, x2) = minOf(a.x, b.x) to maxOf(a.x, b.x)
    val (y1, y2) = minOf(a.y, b.y) to maxOf(a.y, b.y)
    return "[$x1,$y1,$x1,$y2,$x2,$y2,$x2,$y1]"
  }

  fun contains(polygon: List<PointMm>, p: PointMm): Boolean {
    var inside = false
    var j = polygon.lastIndex
    for (i in polygon.indices) {
      val a = polygon[i]
      val b = polygon[j]
      if (
          (a.y > p.y) != (b.y > p.y) &&
              p.x < (b.x - a.x).toDouble() * (p.y - a.y) / (b.y - a.y) + a.x
      ) {
        inside = !inside
      }
      j = i
    }
    return inside
  }

  fun centroid(polygon: List<PointMm>): PointMm {
    require(polygon.isNotEmpty()) { "a room with no outline has no centre" }
    return PointMm(polygon.sumOf { it.x } / polygon.size, polygon.sumOf { it.y } / polygon.size)
  }
}
