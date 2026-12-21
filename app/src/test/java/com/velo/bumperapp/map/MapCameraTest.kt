package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MapCameraTest {
  private val first = MapFrame(300, 399, 350, 399)
  private val reloaded = MapFrame(320, 419, 370, 419)

  @Test
  fun givenPannedMap_whenReloadedWithAnotherFrame_thenTapsUseTheNewFrame() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(30f, -20f)

    val drawn = underTest.layout(reloaded, 400f, 400f)

    assertThat(drawn).isEqualTo(Viewport.fit(reloaded, 400f, 400f))
    assertThat(underTest.toMm(210f, 130f)).isEqualTo(drawn.toMm(reloaded, 210f, 130f))
    assertThat(underTest.toMm(210f, 130f)).isNotEqualTo(drawn.toMm(first, 210f, 130f))
  }

  @Test
  fun givenReloadedMap_whenPanned_thenTheDrawnViewportMoves() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    val fit = underTest.layout(reloaded, 400f, 400f)

    underTest.pan(10f, 5f)

    assertThat(underTest.layout(reloaded, 400f, 400f)).isEqualTo(fit.panned(10f, 5f))
  }

  @Test
  fun givenSameFrame_whenLaidOutAgain_thenPanIsKept() {
    val underTest = MapCamera()
    val fit = underTest.layout(first, 400f, 400f)
    underTest.pan(10f, 5f)

    assertThat(underTest.layout(first, 400f, 400f)).isEqualTo(fit.panned(10f, 5f))
  }

  @Test
  fun givenNoLayoutYet_whenTapped_thenNoPoint() {
    assertThat(MapCamera().toMm(1f, 1f)).isNull()
  }

  @Test
  fun givenPinch_whenZoomingPastTheLimits_thenScaleStaysBetweenHalfAndTwentyTimesFit() {
    val underTest = MapCamera()
    val fit = underTest.layout(first, 400f, 400f)

    underTest.pinch(1000f, 200f, 200f, 0f, 0f)
    val zoomedIn = underTest.layout(first, 400f, 400f).scale
    underTest.pinch(0.00001f, 200f, 200f, 0f, 0f)
    val zoomedOut = underTest.layout(first, 400f, 400f).scale

    assertThat(zoomedIn).isEqualTo(fit.scale * 20)
    assertThat(zoomedOut).isEqualTo(fit.scale / 2)
  }

  @Test
  fun givenViewport_whenZoomedAroundAPoint_thenThatPointStaysPut() {
    val underTest = Viewport(2f, 10f, 20f)

    val zoomed = underTest.zoomed(3f, 110f, 70f, 0.1f..100f)

    assertThat(zoomed.toMm(first, 110f, 70f)).isEqualTo(underTest.toMm(first, 110f, 70f))
    assertThat(zoomed.scale).isEqualTo(6f)
  }
}
