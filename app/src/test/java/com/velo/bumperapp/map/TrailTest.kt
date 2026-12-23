package com.velo.bumperapp.map

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The trail the app keeps of the robot's path, page by page. */
class TrailTest {
  private fun at(x: Int, connected: Boolean = true) = TracePoint(PointMm(x, 0), connected)

  private val underTest = Trail("trace-1", listOf(at(0), at(1)))

  @Test
  fun givenTheNextPointsOfTheSamePath_whenAdded_thenTheyFollow() {
    val trail = underTest.with(Trace("trace-1", 2, listOf(at(2))))

    assertThat(trail).isEqualTo(Trail("trace-1", listOf(at(0), at(1), at(2))))
  }

  @Test
  fun givenAPathFromTheStart_whenAdded_thenItReplacesTheTrail() {
    val trail = underTest.with(Trace("trace-2", 0, listOf(at(9))))

    assertThat(trail).isEqualTo(Trail("trace-2", listOf(at(9))))
  }

  @Test
  fun givenPointsThatDontFollowOn_whenAdded_thenTheTrailStays() {
    assertThat(underTest.with(Trace("trace-1", 5, listOf(at(5))))).isEqualTo(underTest)
    assertThat(underTest.with(Trace("trace-2", 2, listOf(at(2))))).isEqualTo(underTest)
  }

  @Test
  fun givenBreaksInThePath_whenDrawn_thenEachBreakStartsANewLineAndLonePointsAreLeftOut() {
    val trail = Trail("trace-1", listOf(at(0), at(1), at(5, false), at(9, false), at(10), at(11)))

    assertThat(trail.lines())
        .containsExactly(
            listOf(PointMm(0, 0), PointMm(1, 0)),
            listOf(PointMm(9, 0), PointMm(10, 0), PointMm(11, 0)),
        )
  }

  @Test
  fun givenNoPoints_whenDrawn_thenNoLines() {
    assertThat(Trail().lines()).isEmpty()
  }

  @Test
  fun givenAMapWithATrail_whenItsPositionsZonesOrNamesChange_thenTheTrailStays() {
    val map =
        RobotMap("mid-1", MapGrid(), emptyList(), emptyList(), Positions(null, null))
            .withTrail(underTest)

    assertThat(map.withPositions(Positions(PointMm(1, 1), null)).trail).isEqualTo(underTest)
    assertThat(map.withZones(emptyList()).trail).isEqualTo(underTest)
    assertThat(map.withNames(emptyMap()).trail).isEqualTo(underTest)
  }
}
