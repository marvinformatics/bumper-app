package com.velo.bumperapp.map

/** A touch gesture: moves follow the map drawn now; points aimed at a replaced [frame] are null. */
class MapGesture(
    private val camera: MapCamera,
    private val frame: MapFrame,
    width: Float,
    height: Float,
) {
  init {
    camera.layout(frame, width, height)
  }

  fun pan(now: MapFrame, width: Float, height: Float, dx: Float, dy: Float) {
    camera.layout(now, width, height)
    camera.pan(dx, dy)
  }

  fun pinch(
      now: MapFrame,
      width: Float,
      height: Float,
      zoom: Float,
      centroidX: Float,
      centroidY: Float,
      panX: Float,
      panY: Float,
  ) {
    camera.layout(now, width, height)
    camera.pinch(zoom, centroidX, centroidY, panX, panY)
  }

  fun toMm(now: MapFrame, width: Float, height: Float, x: Float, y: Float): PointMm? {
    if (now != frame) return null
    camera.layout(now, width, height)
    return camera.toMm(x, y)
  }
}
