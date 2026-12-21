package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ZoneDraftTest {
  private val square = MmRect(0, 0, 1000, 1000)
  private val diamond =
      listOf(PointMm(0, 500), PointMm(500, 1000), PointMm(1000, 500), PointMm(500, 0))
  private val map = MmRect(-5000, -5000, 5000, 5000)
  private val toScreen = { p: PointMm -> ImagePoint(p.x / 10f, -p.y / 10f) }

  private fun draft() =
      ZoneDraft.of("mid-1", listOf(NoGoZone("7", square.corners), NoGoZone("8", diamond)), map)

  @Test
  fun givenMillimetres_whenSnapped_thenTheNearestCellLineIsUsed() {
    assertThat(ZoneShapes.snap(1024)).isEqualTo(1000)
    assertThat(ZoneShapes.snap(1025)).isEqualTo(1050)
    assertThat(ZoneShapes.snap(-1020)).isEqualTo(-1000)
    assertThat(ZoneShapes.snap(-1030)).isEqualTo(-1050)
  }

  @Test
  fun givenADragShorterThanHalfACell_whenMoved_thenTheZoneStays() {
    assertThat(ZoneShapes.moved(square, 24, -24, map)).isEqualTo(square)
  }

  @Test
  fun givenADrag_whenMoved_thenTheZoneMovesByWholeCellsAndKeepsItsSize() {
    assertThat(ZoneShapes.moved(square, 130, -1010, map)).isEqualTo(MmRect(150, -1000, 1150, 0))
  }

  @Test
  fun givenADragPastTheMapsEdge_whenMoved_thenTheZoneStopsAtTheEdgeKeepingItsSize() {
    assertThat(ZoneShapes.moved(square, 9000, -9000, map))
        .isEqualTo(MmRect(4000, -5000, 5000, -4000))
  }

  @Test
  fun givenACornerDragged_whenResized_thenItLandsOnACellLineAndTheOppositeCornerStays() {
    val underTest = ZoneShapes.resized(square, Corner.TOP_RIGHT, PointMm(1480, 1610), map)

    assertThat(underTest).isEqualTo(MmRect(0, 0, 1500, 1600))
  }

  @Test
  fun givenACornerDraggedPastTheMapsEdge_whenResized_thenItStopsAtTheEdge() {
    assertThat(ZoneShapes.resized(square, Corner.TOP_RIGHT, PointMm(9000, 9000), map))
        .isEqualTo(MmRect(0, 0, 5000, 5000))
  }

  @Test
  fun givenACornerDraggedPastTheOppositeOne_whenResized_thenTheZoneKeepsTheMinimumSize() {
    assertThat(ZoneShapes.resized(square, Corner.TOP_RIGHT, PointMm(100, -500), map))
        .isEqualTo(MmRect(0, 0, ZoneShapes.MIN_MM, ZoneShapes.MIN_MM))
    assertThat(ZoneShapes.resized(square, Corner.BOTTOM_LEFT, PointMm(900, 2000), map))
        .isEqualTo(MmRect(1000 - ZoneShapes.MIN_MM, 1000 - ZoneShapes.MIN_MM, 1000, 1000))
    assertThat(ZoneShapes.resized(square, Corner.TOP_LEFT, PointMm(990, 10), map))
        .isEqualTo(MmRect(1000 - ZoneShapes.MIN_MM, 0, 1000, ZoneShapes.MIN_MM))
  }

  @Test
  fun givenAPoint_whenANewZoneIsCentredOnIt_thenItIsAMetreSquareOnCellLinesInsideTheMap() {
    assertThat(ZoneShapes.centeredOn(PointMm(1020, -30), map))
        .isEqualTo(MmRect(500, -550, 1500, 450))
    assertThat(ZoneShapes.centeredOn(PointMm(4900, 0), map))
        .isEqualTo(MmRect(4000, -500, 5000, 500))
  }

  @Test
  fun givenAZone_whenGrownAndShrunk_thenEachSideMovesByACellDownToTheMinimumSize() {
    assertThat(ZoneShapes.grown(square, 50, map)).isEqualTo(MmRect(-50, -50, 1050, 1050))
    assertThat(ZoneShapes.grown(square, -50, map)).isEqualTo(MmRect(50, 50, 950, 950))
    val smallest = MmRect(0, 0, ZoneShapes.MIN_MM, ZoneShapes.MIN_MM)
    assertThat(ZoneShapes.grown(smallest, -50, map)).isEqualTo(smallest)
  }

  @Test
  fun givenAZoneBelowTheMinimumSize_whenShrunk_thenItStaysAsItIs() {
    val tiny = MmRect(0, 0, 100, 100)

    assertThat(ZoneShapes.grown(tiny, -50, map)).isEqualTo(tiny)
  }

  @Test
  fun givenAZoneAtTheMapsEdge_whenGrown_thenItGrowsOnlyInsideTheMap() {
    val atEdge = MmRect(4000, 0, 5000, 1000)

    assertThat(ZoneShapes.grown(atEdge, 50, map)).isEqualTo(MmRect(3950, -50, 5000, 1050))
  }

  @Test
  fun givenAChosenCornerDragged_whenResized_thenTheCornerMovesByTheFingersTravelWithoutJumping() {
    val underTest = draft().resized(0, Corner.TOP_RIGHT, 20, -10)

    assertThat(underTest.zone(0)!!.rect).isEqualTo(square)
  }

  @Test
  fun givenARectangleInAnyCornerOrder_whenRead_thenItIsEditable() {
    val corners = listOf(PointMm(1000, 0), PointMm(0, 0), PointMm(0, 500), PointMm(1000, 500))

    assertThat(MmRect.of(corners)).isEqualTo(MmRect(0, 0, 1000, 500))
  }

  @Test
  fun givenAShapeThatIsNotAnAxisAlignedRectangle_whenRead_thenItIsReadOnly() {
    val flat = listOf(PointMm(0, 0), PointMm(0, 0), PointMm(1000, 0), PointMm(1000, 0))
    val skewed = listOf(PointMm(0, 0), PointMm(0, 500), PointMm(1000, 600), PointMm(1000, 0))

    assertThat(MmRect.of(diamond)).isNull()
    assertThat(MmRect.of(flat)).isNull()
    assertThat(MmRect.of(skewed)).isNull()
    assertThat(MmRect.of(square.corners.take(3))).isNull()
  }

  @Test
  fun givenAZoneOutsideTheFloor_whenTheDraftIsMade_thenTheBoundsTakeItIn() {
    val far = MmRect(8000, 8000, 9000, 9000)

    val underTest = ZoneDraft.of("mid-1", listOf(NoGoZone("1", far.corners)), map)

    assertThat(underTest.bounds).isEqualTo(MmRect(-5000, -5000, 9000, 9000))
  }

  @Test
  fun givenNoEdits_whenSaved_thenNothingIsWritten() {
    assertThat(draft().changes).isEmpty()
  }

  @Test
  fun givenAMoveAnAddAndADelete_whenSaved_thenEveryNewZoneIsWrittenBeforeAnyDeletion() {
    val underTest = draft().deleted(1).moved(0, 500, 0).added(PointMm(0, 0))

    assertThat(underTest.changes)
        .containsExactly(
            ZoneChange.Replace("7", square.corners, MmRect(500, 0, 1500, 1000)),
            ZoneChange.Add(MmRect(-500, -500, 500, 500)),
            ZoneChange.Delete("8", diamond),
        )
  }

  @Test
  fun givenAZoneMovedBackWhereItWas_whenSaved_thenNothingIsWritten() {
    assertThat(draft().moved(0, 500, 0).moved(0, -500, 0).changes).isEmpty()
  }

  @Test
  fun givenANewZoneDeletedBeforeSaving_whenSaved_thenNothingIsWritten() {
    val added = draft().added(PointMm(0, 0))

    assertThat(added.chosen).isEqualTo(2)
    assertThat(added.deleted(2).changes).isEmpty()
  }

  @Test
  fun givenAReadOnlyZone_whenMovedOrResized_thenItStaysAsTheRobotHasIt() {
    val underTest = draft().moved(1, 500, 0).resized(1, Corner.TOP_RIGHT, 500, 500)

    assertThat(underTest.zone(1)!!.polygon).isEqualTo(diamond)
    assertThat(underTest.changes).isEmpty()
  }

  @Test
  fun givenTheRobotsZones_whenAChangeIsChecked_thenOnlyTheSameShapeUnderTheSameIdCounts() {
    val replace = ZoneChange.Replace("7", square.corners, MmRect(0, 0, 500, 500))

    assertThat(replace.isStillOn(listOf(NoGoZone("7", square.corners)))).isTrue()
    assertThat(replace.isStillOn(listOf(NoGoZone("7", diamond)))).isFalse()
    assertThat(replace.isStillOn(listOf(NoGoZone("9", square.corners)))).isFalse()
    assertThat(ZoneChange.Delete("8", diamond).isStillOn(emptyList())).isFalse()
  }

  @Test
  fun givenTheChosenZone_whenTouchedNearACorner_thenTheHandleIsGrabbed() {
    val underTest = draft().chose(0).grab(PointMm(980, 980), ImagePoint(98f, -98f), 5f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0, Corner.TOP_RIGHT))
  }

  @Test
  fun givenASmallChosenZone_whenTouchedInsideNearItsMiddle_thenItsBodyIsGrabbedNotAHandle() {
    val small = MmRect(0, 0, 300, 300)
    val underTest =
        ZoneDraft.of("mid-1", listOf(NoGoZone("1", small.corners)), map)
            .chose(0)
            .grab(PointMm(120, 120), ImagePoint(12f, -12f), 20f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0))
  }

  @Test
  fun givenASmallChosenZone_whenTouchedOutsideNearACorner_thenTheHandleKeepsItsFullReach() {
    val small = MmRect(0, 0, 300, 300)
    val underTest =
        ZoneDraft.of("mid-1", listOf(NoGoZone("1", small.corners)), map)
            .chose(0)
            .grab(PointMm(-150, -150), ImagePoint(-15f, 15f), 25f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0, Corner.BOTTOM_LEFT))
  }

  @Test
  fun givenAZoneThatIsNotChosen_whenTouchedNearACorner_thenItsBodyIsGrabbed() {
    val underTest = draft().grab(PointMm(980, 980), ImagePoint(98f, -98f), 5f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0))
  }

  @Test
  fun givenAReadOnlyZoneOnTop_whenTouched_thenTapAndDragPickTheSameZoneSoNothingIsDragged() {
    assertThat(draft().under(PointMm(500, 500))).isEqualTo(1)
    assertThat(draft().grab(PointMm(500, 500), ImagePoint(50f, -50f), 5f, toScreen)).isNull()
    assertThat(draft().under(PointMm(50, 50))).isEqualTo(0)
    assertThat(draft().grab(PointMm(50, 50), ImagePoint(5f, -5f), 5f, toScreen))
        .isEqualTo(ZoneGrab(0))
    assertThat(draft().under(PointMm(4000, 4000))).isNull()
  }

  @Test
  fun givenZones_whenNextIsChosenRepeatedly_thenItCyclesThroughThem() {
    assertThat(draft().next().chosen).isEqualTo(0)
    assertThat(draft().next().next().chosen).isEqualTo(1)
    assertThat(draft().next().next().next().chosen).isEqualTo(0)
  }
}
