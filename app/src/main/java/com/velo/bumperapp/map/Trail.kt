package com.velo.bumperapp.map

/** A point of the robot's path; not [connected] where the path breaks off before it. */
data class TracePoint(val at: PointMm, val connected: Boolean)

/** Points of path [id] from the [start]th on, as the hub sent them. */
data class Trace(val id: String?, val start: Int, val points: List<TracePoint>)

/** The path of the robot's current job, as far as the app has read it. */
data class Trail(val id: String? = null, val points: List<TracePoint> = emptyList()) {
  val lines: List<List<PointMm>> by lazy {
    points
        .fold(mutableListOf<MutableList<PointMm>>()) { lines, p ->
          if (!p.connected || lines.isEmpty()) lines.add(mutableListOf())
          lines.last().add(p.at)
          lines
        }
        .filter { it.size > 1 }
  }

  fun with(trace: Trace) =
      when {
        trace.start == 0 && (trace.id != null || points.isEmpty()) -> Trail(trace.id, trace.points)
        trace.id == id && trace.start == points.size -> Trail(id, points + trace.points)
        else -> this
      }
}

/** Where a point in mm lands on screen: x0 + x × perMm across, y0 − y × perMm down. */
data class MmToScreen(val x0: Float, val y0: Float, val perMm: Float) {
  companion object {
    fun of(viewport: Viewport, frame: MapFrame) =
        MmToScreen(
            viewport.offsetX + viewport.scale * (MapGrid.ORIGIN - frame.rowMin),
            viewport.offsetY + viewport.scale * (frame.colMax + 1 - MapGrid.ORIGIN),
            viewport.scale / MapGrid.MM_PER_CELL,
        )
  }
}
