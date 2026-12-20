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
  fun givenFrame_whenRendered_thenRowsRunRightAndColumnsRunUp() {
    val underTest = MapGrid()
    underTest.place(
        27,
        TestLzma.piece { row, col -> if (row == 99 && col == 99) MapGrid.WALL else 0 },
    )
    val frame = MapFrame(398, 399, 398, 399)

    val pixels = underTest.pixels(frame, intArrayOf(0, 1, 2, 3), unknown = -1)

    assertThat(pixels).containsExactly(0, 2, 0, 0)
  }

  @Test
  fun givenOriginInMillimetres_whenMappedToTheImage_thenLandsOnCell400() {
    val frame = MapFrame(rowMin = 300, rowMax = 500, colMin = 350, colMax = 450)

    assertThat(frame.toImage(PointMm(0, 0))).isEqualTo(ImagePoint(100f, 50f))
    assertThat(frame.toImage(PointMm(500, 1000))).isEqualTo(ImagePoint(110f, 30f))
  }

  @Test
  fun givenImagePoint_whenMappedToMillimetresAndBack_thenRoundTrips() {
    val frame = MapFrame(rowMin = 300, rowMax = 500, colMin = 350, colMax = 450)
    val point = PointMm(-3975, 2425)

    assertThat(frame.toMm(frame.toImage(point))).isEqualTo(point)
  }
}
