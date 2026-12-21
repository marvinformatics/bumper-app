package com.velo.bumperapp.map

/** A touch gesture: moves follow the map drawn now; points aimed at a replaced map are null. */
class MapGesture(
    private val camera: MapCamera,
    private val frame: MapFrame,
    private val width: Float,
    private val height: Float,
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
    if (now != frame || width != this.width || height != this.height) return null
    camera.layout(now, width, height)
    return camera.toMm(x, y)
  }
}
