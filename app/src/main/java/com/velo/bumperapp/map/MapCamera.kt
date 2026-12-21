package com.velo.bumperapp.map

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Which part of the map is on screen. Gestures and drawing share one instance for the life of the
 * map view, so a reloaded map refits here instead of leaving gestures with a stale viewport.
 */
class MapCamera {
  private var frame: MapFrame? = null
  private var width = 0f
  private var height = 0f
  private var limits = 1f..1f

  var viewport by mutableStateOf<Viewport?>(null)
    private set

  /** The viewport to draw `frame` with; refits when the frame or the canvas size changes. */
  fun layout(frame: MapFrame, width: Float, height: Float): Viewport {
    val current = viewport
    if (current != null && frame == this.frame && width == this.width && height == this.height) {
      return current
    }
    val fit = Viewport.fit(frame, width, height)
    this.frame = frame
    this.width = width
    this.height = height
    limits = fit.scale / MIN_ZOOM..fit.scale * MAX_ZOOM
    viewport = fit
    return fit
  }

  fun pinch(zoom: Float, centroidX: Float, centroidY: Float, panX: Float, panY: Float) {
    viewport = viewport?.zoomed(zoom, centroidX, centroidY, limits)?.panned(panX, panY)
  }

  fun pan(dx: Float, dy: Float) {
    viewport = viewport?.panned(dx, dy)
  }

  /** The map point under a screen point, in the frame that is on screen. */
  fun toMm(x: Float, y: Float): PointMm? {
    val frame = frame ?: return null
    return viewport?.toMm(frame, x, y)
  }

  private companion object {
    const val MIN_ZOOM = 2f
    const val MAX_ZOOM = 20f
  }
}
