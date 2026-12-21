package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class MapGridTest {

  @Test
  fun givenPieceTen_whenPlaced_thenFillsRows100To199AndColumns200To299() {
    val underTest = MapGrid()

    underTest.place(
        10,
        TestLzma.piece { row, col -> if (row == 0 || col == 99) MapGrid.WALL else MapGrid.FLOOR },
    )

    assertThat(underTest[100, 200]).isEqualTo(MapGrid.WALL)
    assertThat(underTest[150, 299]).isEqualTo(MapGrid.WALL)
    assertThat(underTest[150, 250]).isEqualTo(MapGrid.FLOOR)
    assertThat(underTest[99, 250]).isEqualTo(MapGrid.EMPTY)
    assertThat(underTest[150, 199]).isEqualTo(MapGrid.EMPTY)
    assertThat(underTest[200, 250]).isEqualTo(MapGrid.EMPTY)
    assertThat(underTest[150, 300]).isEqualTo(MapGrid.EMPTY)
  }

  @Test
  fun givenLastPiece_whenPlaced_thenFillsTheBottomRightCorner() {
    val underTest = MapGrid()

    underTest.place(63, TestLzma.piece { _, _ -> MapGrid.CARPET })

    assertThat(underTest[700, 700]).isEqualTo(MapGrid.CARPET)
    assertThat(underTest[799, 799]).isEqualTo(MapGrid.CARPET)
    assertThat(underTest[699, 799]).isEqualTo(MapGrid.EMPTY)
  }

  @Test
  fun givenPieceOfWrongSize_whenPlaced_thenFails() {
    assertThatThrownBy { MapGrid().place(0, ByteArray(99)) }
        .isInstanceOf(IllegalArgumentException::class.java)
        .hasMessageContaining("99 cells")
  }

  @Test
  fun givenEmptyGrid_whenFramed_thenNoFrame() {
    assertThat(MapGrid().frame()).isNull()
  }

  @Test
  fun givenFloorAroundTheOrigin_whenFramed_thenCropsToItPlusTheMargin() {
    val underTest = MapGrid()
    underTest.place(
        27,
        TestLzma.piece { row, col -> if (row in 90..99 && col in 95..99) MapGrid.FLOOR else 0 },
    )

    val frame = underTest.frame(margin = 2)

    assertThat(frame).isEqualTo(MapFrame(rowMin = 388, rowMax = 401, colMin = 393, colMax = 401))
  }

  @Test
  fun givenOffDiagonalCell_whenRendered_thenRowsRunRightAndColumnsRunUp() {
    val underTest = MapGrid()
    underTest.place(
        27,
        TestLzma.piece { row, col -> if (row == 98 && col == 99) MapGrid.WALL else 0 },
    )
    val frame = MapFrame(398, 399, 398, 399)

    val pixels = underTest.pixels(frame, intArrayOf(0, 1, 2, 3), unknown = -1)

    assertThat(pixels).containsExactly(2, 0, 0, 0)
  }

  @Test
  fun givenCentreOfACell_whenMappedToTheImage_thenLandsInThePixelThatDrawsIt() {
    val frame = MapFrame(398, 399, 398, 399)
    val centreOfRow398Column399 = PointMm(-75, -25)

    assertThat(frame.toImage(centreOfRow398Column399)).isEqualTo(ImagePoint(0.5f, 0.5f))
  }

  @Test
  fun givenOriginInMillimetres_whenMappedToTheImage_thenLandsOnTheCornerOfCell400() {
    val frame = MapFrame(rowMin = 300, rowMax = 500, colMin = 350, colMax = 450)

    assertThat(frame.toImage(PointMm(0, 0))).isEqualTo(ImagePoint(100f, 51f))
    assertThat(frame.toImage(PointMm(500, 1000))).isEqualTo(ImagePoint(110f, 31f))
  }

  @Test
  fun givenImagePoint_whenMappedToMillimetresAndBack_thenRoundTrips() {
    val frame = MapFrame(rowMin = 300, rowMax = 500, colMin = 350, colMax = 450)
    val point = PointMm(-1000, 2000)

    assertThat(frame.toMm(frame.toImage(point))).isEqualTo(point)
  }

  @Test
  fun givenTwoFramesOfTheSameMap_whenTheSameSpotIsTapped_thenEachUsesItsOwnCrop() {
    val before = MapFrame(rowMin = 300, rowMax = 500, colMin = 350, colMax = 450)
    val after = MapFrame(rowMin = 320, rowMax = 500, colMin = 350, colMax = 470)
    val viewport = Viewport(scale = 2f, offsetX = 10f, offsetY = 20f)

    assertThat(viewport.toMm(before, 210f, 122f)).isEqualTo(PointMm(0, 0))
    assertThat(viewport.toMm(after, 210f, 122f)).isEqualTo(PointMm(1000, 1000))
  }

  @Test
  fun givenFrame_whenFitted_thenCentresItAndRoundTripsThroughTheScreen() {
    val frame = MapFrame(rowMin = 300, rowMax = 399, colMin = 350, colMax = 399)

    val underTest = Viewport.fit(frame, width = 400f, height = 400f)

    assertThat(underTest).isEqualTo(Viewport(4f, 0f, 100f))
    val point = PointMm(-1000, 500)
    val screen = underTest.toScreen(frame, point)
    assertThat(underTest.toMm(frame, screen.x, screen.y)).isEqualTo(point)
  }
}
