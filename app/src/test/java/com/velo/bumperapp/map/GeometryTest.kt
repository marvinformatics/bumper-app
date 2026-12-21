package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class GeometryTest {

  @Test
  fun givenRoomOutline_whenParsed_thenGivesEachPointInOrder() {
    val underTest = Geometry.parseRoom("-100,200;300,-400;0,0")

    assertThat(underTest).containsExactly(PointMm(-100, 200), PointMm(300, -400), PointMm(0, 0))
  }

  @Test
  fun givenRoomOutlineWithTrailingSeparator_whenParsed_thenIgnoresTheEmptyEntry() {
    assertThat(Geometry.parseRoom("1,2;3,4;")).containsExactly(PointMm(1, 2), PointMm(3, 4))
  }

  @Test
  fun givenNoGoZone_whenParsed_thenGivesTheFourCorners() {
    val underTest = Geometry.parseZone("[1000,-500,1000,500,2000,500,2000,-500]")

    assertThat(underTest)
        .containsExactly(
            PointMm(1000, -500),
            PointMm(1000, 500),
            PointMm(2000, 500),
            PointMm(2000, -500),
        )
  }

  @Test
  fun givenNoGoZoneWithOddCoordinates_whenParsed_thenFails() {
    assertThatThrownBy { Geometry.parseZone("[1,2,3]") }
        .isInstanceOf(IllegalArgumentException::class.java)
  }

  @Test
  fun givenCornersInAnyOrder_whenCustomArea_thenMinimumCornerComesFirst() {
    assertThat(Geometry.customArea(PointMm(500, -100), PointMm(-200, 300)))
        .isEqualTo("-200,-100,500,300;")
  }

  @Test
  fun givenCorners_whenZoneRectangle_thenGivesTheRobotsFourCornerList() {
    val underTest = Geometry.zoneRectangle(PointMm(2000, 500), PointMm(1000, -500))

    assertThat(underTest).isEqualTo("[1000,-500,1000,500,2000,500,2000,-500]")
    assertThat(Geometry.parseZone(underTest)).hasSize(4)
  }

  @Test
  fun givenLShapedRoom_whenHitTested_thenOnlyPointsInsideHit() {
    val room = Geometry.parseRoom("0,0;200,0;200,100;100,100;100,200;0,200")

    assertThat(Geometry.contains(room, PointMm(50, 150))).isTrue()
    assertThat(Geometry.contains(room, PointMm(150, 50))).isTrue()
    assertThat(Geometry.contains(room, PointMm(150, 150))).isFalse()
    assertThat(Geometry.contains(room, PointMm(-1, 50))).isFalse()
  }
}
