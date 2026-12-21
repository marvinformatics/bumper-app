package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MapGestureTest {
  private val first = MapFrame(300, 399, 350, 399)
  private val reloaded = MapFrame(320, 419, 370, 419)
  private val tap = Touch(120f, 80f, 123f, 82f, moved = false, multiTouch = false)
  private val drag = Touch(120f, 80f, 220f, 180f, moved = true, multiTouch = false)
  private val notATap: () -> Boolean = { error("only a tap can be a double-tap") }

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
  fun givenTheCanvasResized_whenAPointIsConverted_thenItIsNull() {
    val camera = MapCamera()
    val underTest = MapGesture(camera, first, 400f, 400f)

    val corner = underTest.toMm(first, 400f, 600f, 120f, 80f)

    assertThat(corner).isNull()
  }

  @Test
  fun givenNoReload_whenATapIsReleased_thenItIsATapAtTheDrawnPoint() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, tap, false) { false }

    assertThat(release)
        .isEqualTo(Release.Tap(Viewport.fit(first, 400f, 400f).toMm(first, 120f, 80f)))
  }

  @Test
  fun givenNoReload_whenARectangleIsReleased_thenItIsARectangleBetweenTheCorners() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, drag, true, notATap)

    val fit = Viewport.fit(first, 400f, 400f)
    assertThat(release)
        .isEqualTo(Release.Rectangle(fit.toMm(first, 120f, 80f), fit.toMm(first, 220f, 180f)))
  }

  @Test
  fun givenATapJustBefore_whenARectangleIsReleased_thenItIsARectangle() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, drag, true) { true }

    assertThat(release).isInstanceOf(Release.Rectangle::class.java)
  }

  @Test
  fun givenNoReload_whenAPanIsReleased_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, drag, false, notATap)

    assertThat(release).isEqualTo(Release.None)
  }

  @Test
  fun givenNoReload_whenTheSecondTapOfADoubleTapIsReleased_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, tap, false) { true }

    assertThat(release).isEqualTo(Release.None)
  }

  @Test
  fun givenAReloadMidTap_whenReleased_thenTheTapIsDropped() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(reloaded, 400f, 400f, tap, false) { false }

    assertThat(release).isEqualTo(Release.Dropped)
  }

  @Test
  fun givenTheCanvasResizedMidDrag_whenTheRectangleIsReleased_thenItIsDropped() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 600f, drag, true, notATap)

    assertThat(release).isEqualTo(Release.Dropped)
  }

  @Test
  fun givenAReloadMidPan_whenReleased_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(reloaded, 400f, 400f, drag, false, notATap)

    assertThat(release).isEqualTo(Release.None)
  }

  @Test
  fun givenNoReload_whenAPinchIsReleasedInARectangleMode_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(first, 400f, 400f, drag.copy(multiTouch = true), true, notATap)

    assertThat(release).isEqualTo(Release.None)
  }

  @Test
  fun givenAReloadMidPinch_whenReleased_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release =
        underTest.release(reloaded, 400f, 400f, drag.copy(multiTouch = true), true, notATap)

    assertThat(release).isEqualTo(Release.None)
  }

  @Test
  fun givenAReload_whenTheSecondTapOfADoubleTapIsReleased_thenNothingIsReported() {
    val underTest = MapGesture(MapCamera(), first, 400f, 400f)

    val release = underTest.release(reloaded, 400f, 400f, tap, false) { true }

    assertThat(release).isEqualTo(Release.None)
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
