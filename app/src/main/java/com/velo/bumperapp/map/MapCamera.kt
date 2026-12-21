package com.velo.bumperapp.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * Which part of the map is on screen. Gestures and drawing share one instance for the life of the
 * map view, so a reloaded map refits here instead of leaving gestures with a stale viewport.
 */
class MapCamera {
  private var frame: MapFrame? = null
  private var width = 0f
  private var height = 0f
  private var limits = 1f..1f
  private var lastTap: Triple<Float, Float, Long>? = null

  var viewport by mutableStateOf<Viewport?>(null)
    private set

  /** The viewport to draw `frame` on a canvas of this size with; reads state, never writes it. */
  fun viewportFor(frame: MapFrame, width: Float, height: Float): Viewport {
    val current = viewport
    return if (current != null && isLaidOut(frame, width, height)) current
    else Viewport.fit(frame, width, height)
  }

  fun layout(frame: MapFrame, width: Float, height: Float) {
    if (viewport != null && isLaidOut(frame, width, height)) return
    this.frame = frame
    this.width = width
    this.height = height
    refit()
  }

  private fun isLaidOut(frame: MapFrame, width: Float, height: Float) =
      frame == this.frame && width == this.width && height == this.height

  /** Back to the whole map, centred. */
  fun refit() {
    val frame = frame ?: return
    val fit = Viewport.fit(frame, width, height)
    limits = fit.scale * ZOOM_OUT_LIMIT..fit.scale * ZOOM_IN_LIMIT
    viewport = fit
  }

  fun pinch(zoom: Float, centroidX: Float, centroidY: Float, panX: Float, panY: Float) {
    viewport = viewport?.zoomed(zoom, centroidX, centroidY, limits)?.panned(panX, panY)?.kept()
  }

  fun pan(dx: Float, dy: Float) {
    viewport = viewport?.panned(dx, dy)?.kept()
  }

  /**
   * Records a tap at (x, y); when it follows the previous tap within `timeoutMillis` and `slop`
   * pixels, refits and returns true, so the caller drops it as a map tap.
   */
  fun doubleTapped(x: Float, y: Float, atMillis: Long, timeoutMillis: Long, slop: Float): Boolean {
    val previous = lastTap
    val double =
        previous != null &&
            atMillis - previous.third <= timeoutMillis &&
            abs(x - previous.first) <= slop &&
            abs(y - previous.second) <= slop
    lastTap = if (double) null else Triple(x, y, atMillis)
    if (double) refit()
    return double
  }

  /** Keeps at least [VISIBLE_PX] of the map (or all of it, when smaller) on screen on each axis. */
  private fun Viewport.kept(): Viewport {
    val frame = frame ?: return this
    val mapWidth = frame.width * scale
    val mapHeight = frame.height * scale
    val keepX = minOf(VISIBLE_PX, mapWidth, width)
    val keepY = minOf(VISIBLE_PX, mapHeight, height)
    return copy(
        offsetX = offsetX.coerceIn(keepX - mapWidth, width - keepX),
        offsetY = offsetY.coerceIn(keepY - mapHeight, height - keepY),
    )
  }

  fun center(): PointMm? = toMm(width / 2, height / 2)

  fun toScreen(p: PointMm): ImagePoint? {
    val frame = frame ?: return null
    return viewport?.toScreen(frame, p)
  }

  /** The map point under a screen point, in the frame that is on screen. */
  fun toMm(x: Float, y: Float): PointMm? {
    val frame = frame ?: return null
    return viewport?.toMm(frame, x, y)
  }

  private companion object {
    const val ZOOM_OUT_LIMIT = 0.5f
    const val ZOOM_IN_LIMIT = 20f
    const val VISIBLE_PX = 96f
  }
}
