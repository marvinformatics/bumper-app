package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class MapCameraTest {
  private val first = MapFrame(300, 399, 350, 399)
  private val reloaded = MapFrame(320, 419, 370, 419)
  private val fitFirst = Viewport.fit(first, 400f, 400f)
  private val fitReloaded = Viewport.fit(reloaded, 400f, 400f)

  @Test
  fun givenPannedMap_whenReloadedWithAnotherFrame_thenTapsUseTheNewFrame() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(30f, -20f)

    underTest.layout(reloaded, 400f, 400f)

    val drawn = underTest.viewportFor(reloaded, 400f, 400f)
    assertThat(drawn).isEqualTo(fitReloaded)
    assertThat(underTest.toMm(210f, 130f)).isEqualTo(drawn.toMm(reloaded, 210f, 130f))
    assertThat(underTest.toMm(210f, 130f)).isNotEqualTo(drawn.toMm(first, 210f, 130f))
  }

  @Test
  fun givenPannedMap_whenReloadedWithASameSizeFrame_thenTheNewFrameIsDrawnFitted() {
    val sameSize = MapFrame(400, 499, 450, 499)
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(30f, -20f)

    val drawn = underTest.viewportFor(sameSize, 400f, 400f)

    assertThat(drawn).isEqualTo(Viewport.fit(sameSize, 400f, 400f))
    assertThat(underTest.viewport).isEqualTo(fitFirst.panned(30f, -20f))
  }

  @Test
  fun givenPannedMap_whenTheCanvasIsResized_thenTheMapIsDrawnFittedToTheNewSize() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(30f, -20f)

    val drawn = underTest.viewportFor(first, 600f, 300f)

    assertThat(drawn).isEqualTo(Viewport.fit(first, 600f, 300f))
  }

  @Test
  fun givenPannedMap_whenDrawnAgain_thenThePanIsKept() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(30f, -20f)

    val drawn = underTest.viewportFor(first, 400f, 400f)

    assertThat(drawn).isEqualTo(fitFirst.panned(30f, -20f))
  }

  @Test
  fun givenReloadedMap_whenPanned_thenTheDrawnViewportMoves() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.layout(reloaded, 400f, 400f)

    underTest.pan(10f, 5f)

    assertThat(underTest.viewportFor(reloaded, 400f, 400f)).isEqualTo(fitReloaded.panned(10f, 5f))
  }

  @Test
  fun givenSameFrame_whenLaidOutAgain_thenPanIsKept() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(10f, 5f)

    underTest.layout(first, 400f, 400f)

    assertThat(underTest.viewportFor(first, 400f, 400f)).isEqualTo(fitFirst.panned(10f, 5f))
  }

  @Test
  fun givenFittedMap_whenPannedFarOff_thenPartOfItStaysOnScreen() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)

    underTest.pan(-10_000f, 10_000f)

    val viewport = underTest.viewportFor(first, 400f, 400f)
    assertThat(viewport.offsetX + first.width * viewport.scale).isEqualTo(96f)
    assertThat(viewport.offsetY).isEqualTo(400f - 96f)
  }

  @Test
  fun givenPannedAndZoomedMap_whenDoubleTapped_thenRefits() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pinch(3f, 100f, 100f, 0f, 0f)
    underTest.pan(40f, 40f)

    val firstTap = underTest.doubleTapped(200f, 200f, 1_000, 300, 30f)
    val secondTap = underTest.doubleTapped(210f, 195f, 1_200, 300, 30f)

    assertThat(firstTap).isFalse()
    assertThat(secondTap).isTrue()
    assertThat(underTest.viewportFor(first, 400f, 400f)).isEqualTo(fitFirst)
  }

  @Test
  fun givenTwoTaps_whenTooFarApartInTimeOrSpace_thenNoRefit() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pan(40f, 40f)

    underTest.doubleTapped(200f, 200f, 1_000, 300, 30f)
    val late = underTest.doubleTapped(200f, 200f, 1_400, 300, 30f)
    val far = underTest.doubleTapped(300f, 200f, 1_500, 300, 30f)

    assertThat(late).isFalse()
    assertThat(far).isFalse()
    assertThat(underTest.viewport).isNotEqualTo(fitFirst)
  }

  @Test
  fun givenNoLayoutYet_whenTapped_thenNoPoint() {
    assertThat(MapCamera().toMm(1f, 1f)).isNull()
    assertThat(MapCamera().toScreen(PointMm(0, 0))).isNull()
    assertThat(MapCamera().center()).isNull()
  }

  @Test
  fun givenPannedAndZoomedMap_whenAMapPointIsPlacedOnScreen_thenTouchingThereGivesItBack() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)
    underTest.pinch(3f, 120f, 80f, 25f, -40f)
    val point = PointMm(-2_500, -1_000)

    val screen = underTest.toScreen(point)!!

    assertThat(screen).isEqualTo(underTest.viewport!!.toScreen(first, point))
    assertThat(underTest.toMm(screen.x, screen.y)).isEqualTo(point)
  }

  @Test
  fun givenPannedMap_whenTheCentreIsAsked_thenItIsTheMapPointInTheMiddleOfTheView() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 300f)
    underTest.pan(30f, -20f)

    assertThat(underTest.center()).isEqualTo(underTest.toMm(200f, 150f))
    assertThat(underTest.center()).isNotEqualTo(fitFirst.toMm(first, 200f, 150f))
  }

  @Test
  fun givenPinch_whenZoomingPastTheLimits_thenScaleStaysBetweenHalfAndTwentyTimesFit() {
    val underTest = MapCamera()
    underTest.layout(first, 400f, 400f)

    underTest.pinch(1000f, 200f, 200f, 0f, 0f)
    val zoomedIn = underTest.viewportFor(first, 400f, 400f).scale
    underTest.pinch(0.00001f, 200f, 200f, 0f, 0f)
    val zoomedOut = underTest.viewportFor(first, 400f, 400f).scale

    assertThat(zoomedIn).isEqualTo(fitFirst.scale * 20)
    assertThat(zoomedOut).isEqualTo(fitFirst.scale / 2)
  }

  @Test
  fun givenViewport_whenZoomedAroundAPoint_thenThatPointStaysPut() {
    val underTest = Viewport(2f, 10f, 20f)

    val zoomed = underTest.zoomed(3f, 110f, 70f, 0.1f..100f)

    assertThat(zoomed.toMm(first, 110f, 70f)).isEqualTo(underTest.toMm(first, 110f, 70f))
    assertThat(zoomed.scale).isEqualTo(6f)
  }
}
