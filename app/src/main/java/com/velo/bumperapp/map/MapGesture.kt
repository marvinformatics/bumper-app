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

  fun release(
      now: MapFrame,
      width: Float,
      height: Float,
      touch: Touch,
      drawsRectangle: Boolean,
      doubleTapped: () -> Boolean,
  ): Release {
    if (touch.multiTouch || touch.moved && !drawsRectangle) return Release.None
    if (!touch.moved && doubleTapped()) return Release.None
    val a = toMm(now, width, height, touch.startX, touch.startY)
    val b = toMm(now, width, height, touch.endX, touch.endY)
    return when {
      a == null || b == null -> Release.Dropped
      !touch.moved -> Release.Tap(a)
      else -> Release.Rectangle(a, b)
    }
  }
}

/** Where a gesture went on screen, in pixels. */
data class Touch(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val moved: Boolean,
    val multiTouch: Boolean,
)

/** What a finished gesture asks of the map screen. */
sealed interface Release {
  /** A tap on the map at this point. */
  data class Tap(val at: PointMm) : Release

  /** A rectangle drawn between these corners. */
  data class Rectangle(val a: PointMm, val b: PointMm) : Release

  /** A tap or rectangle aimed at a map that changed before it ended. */
  data object Dropped : Release

  /** A pan, a pinch or a double-tap: the camera already handled it. */
  data object None : Release
}
