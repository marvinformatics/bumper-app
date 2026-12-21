package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ZoneDraftTest {
  private val square = MmRect(0, 0, 1000, 1000)
  private val diamond =
      listOf(PointMm(0, 500), PointMm(500, 1000), PointMm(1000, 500), PointMm(500, 0))

  private fun draft() = ZoneDraft.of(listOf(NoGoZone("7", square.corners), NoGoZone("8", diamond)))

  @Test
  fun givenMillimetres_whenSnapped_thenTheNearestCellLineIsUsed() {
    assertThat(ZoneShapes.snap(1024)).isEqualTo(1000)
    assertThat(ZoneShapes.snap(1025)).isEqualTo(1050)
    assertThat(ZoneShapes.snap(-1020)).isEqualTo(-1000)
    assertThat(ZoneShapes.snap(-1030)).isEqualTo(-1050)
  }

  @Test
  fun givenADragShorterThanHalfACell_whenMoved_thenTheZoneStays() {
    assertThat(ZoneShapes.moved(square, 24, -24)).isEqualTo(square)
  }

  @Test
  fun givenADrag_whenMoved_thenTheZoneMovesByWholeCellsAndKeepsItsSize() {
    assertThat(ZoneShapes.moved(square, 130, -1010)).isEqualTo(MmRect(150, -1000, 1150, 0))
  }

  @Test
  fun givenACornerDragged_whenResized_thenItLandsOnACellLineAndTheOppositeCornerStays() {
    val underTest = ZoneShapes.resized(square, Corner.TOP_RIGHT, PointMm(1480, 1610))

    assertThat(underTest).isEqualTo(MmRect(0, 0, 1500, 1600))
  }

  @Test
  fun givenACornerDraggedPastTheOppositeOne_whenResized_thenTheZoneKeepsTheMinimumSize() {
    assertThat(ZoneShapes.resized(square, Corner.TOP_RIGHT, PointMm(100, -500)))
        .isEqualTo(MmRect(0, 0, ZoneShapes.MIN_MM, ZoneShapes.MIN_MM))
    assertThat(ZoneShapes.resized(square, Corner.BOTTOM_LEFT, PointMm(900, 2000)))
        .isEqualTo(MmRect(1000 - ZoneShapes.MIN_MM, 1000 - ZoneShapes.MIN_MM, 1000, 1000))
    assertThat(ZoneShapes.resized(square, Corner.TOP_LEFT, PointMm(990, 10)))
        .isEqualTo(MmRect(1000 - ZoneShapes.MIN_MM, 0, 1000, ZoneShapes.MIN_MM))
  }

  @Test
  fun givenAPoint_whenANewZoneIsCentredOnIt_thenItIsAMetreSquareOnCellLines() {
    assertThat(ZoneShapes.centeredOn(PointMm(1020, -30))).isEqualTo(MmRect(500, -550, 1500, 450))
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
  fun givenNoEdits_whenSaved_thenNothingIsWritten() {
    assertThat(draft().changes).isEmpty()
  }

  @Test
  fun givenAMoveAnAddAndADelete_whenSaved_thenEveryNewZoneIsWrittenBeforeAnyDeletion() {
    val underTest = draft().deleted(1).moved(0, 500, 0).added(MmRect(0, 0, 300, 300))

    assertThat(underTest.changes)
        .containsExactly(
            ZoneChange.Replace("7", MmRect(500, 0, 1500, 1000)),
            ZoneChange.Add(MmRect(0, 0, 300, 300)),
            ZoneChange.Delete("8"),
        )
  }

  @Test
  fun givenAZoneMovedBackWhereItWas_whenSaved_thenNothingIsWritten() {
    assertThat(draft().moved(0, 500, 0).moved(0, -500, 0).changes).isEmpty()
  }

  @Test
  fun givenANewZoneDeletedBeforeSaving_whenSaved_thenNothingIsWritten() {
    val added = draft().added(MmRect(0, 0, 300, 300))

    assertThat(added.deleted(added.zones.last().key).changes).isEmpty()
  }

  @Test
  fun givenAReadOnlyZone_whenMovedOrResized_thenItStaysAsTheRobotHasIt() {
    val underTest = draft().moved(1, 500, 0).resized(1, Corner.TOP_RIGHT, PointMm(5000, 5000))

    assertThat(underTest.zone(1)!!.polygon).isEqualTo(diamond)
    assertThat(underTest.changes).isEmpty()
  }

  @Test
  fun givenTheChosenZone_whenTouchedNearACorner_thenTheHandleIsGrabbed() {
    val toScreen = { p: PointMm -> ImagePoint(p.x / 10f, -p.y / 10f) }

    val underTest = draft().grab(PointMm(980, 980), ImagePoint(98f, -98f), 0, 5f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0, Corner.TOP_RIGHT))
  }

  @Test
  fun givenAZoneThatIsNotChosen_whenTouchedNearACorner_thenItsBodyIsGrabbed() {
    val toScreen = { p: PointMm -> ImagePoint(p.x / 10f, -p.y / 10f) }

    val underTest = draft().grab(PointMm(980, 980), ImagePoint(98f, -98f), null, 5f, toScreen)

    assertThat(underTest).isEqualTo(ZoneGrab(0))
  }

  @Test
  fun givenAReadOnlyZoneOnTop_whenTouched_thenOnlyTheEditableZoneBelowIsGrabbed() {
    val toScreen = { p: PointMm -> ImagePoint(p.x / 10f, -p.y / 10f) }

    assertThat(draft().grab(PointMm(500, 500), ImagePoint(50f, -50f), null, 5f, toScreen))
        .isEqualTo(ZoneGrab(0))
    assertThat(draft().grab(PointMm(1100, 500), ImagePoint(110f, -50f), null, 5f, toScreen))
        .isNull()
  }

  @Test
  fun givenAReadOnlyZone_whenTapped_thenItCanBeChosenForDeletion() {
    assertThat(draft().under(PointMm(500, 500))).isEqualTo(1)
    assertThat(draft().under(PointMm(50, 50))).isEqualTo(0)
    assertThat(draft().under(PointMm(5000, 5000))).isNull()
  }
}
