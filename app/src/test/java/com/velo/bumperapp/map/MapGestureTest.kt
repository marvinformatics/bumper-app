package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MapGestureTest {
  private val first = MapFrame(300, 399, 350, 399)
  private val reloaded = MapFrame(320, 419, 370, 419)

  @Test
  fun givenNoReload_whenARectangleIsDrawn_thenItsCornersConvertWithTheDrawnFrame() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)

    val corner = underTest.toMm(first, 400f, 400f, 120f, 80f)

    assertThat(corner).isEqualTo(Viewport.fit(first, 400f, 400f).toMm(first, 120f, 80f))
  }

  @Test
  fun givenAReloadMidDrag_whenTheRectangleIsReleased_thenNoCornerIsSent() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)

    val corner = underTest.toMm(reloaded, 400f, 400f, 120f, 80f)

    assertThat(corner).isNull()
  }

  @Test
  fun givenTheCanvasResizedMidDrag_whenTheRectangleIsReleased_thenNoCornerIsSent() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)

    val corner = underTest.toMm(first, 400f, 600f, 120f, 80f)

    assertThat(corner).isNull()
  }

  @Test
  fun givenAReloadMidDrag_whenPanned_thenTheDrawnViewportMoves() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)
    underTest.pan(first, 400f, 400f, 30f, -20f)

    underTest.pan(reloaded, 400f, 400f, 10f, 5f)

    assertThat(camera.viewportFor(reloaded, 400f, 400f))
        .isEqualTo(Viewport.fit(reloaded, 400f, 400f).panned(10f, 5f))
  }

  @Test
  fun givenAReloadMidPinch_whenPinched_thenTheDrawnViewportZooms() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)

    underTest.pinch(reloaded, 400f, 400f, 1.5f, 200f, 200f, 0f, 0f)

    assertThat(camera.viewportFor(reloaded, 400f, 400f).scale)
        .isEqualTo(Viewport.fit(reloaded, 400f, 400f).scale * 1.5f)
  }
}
