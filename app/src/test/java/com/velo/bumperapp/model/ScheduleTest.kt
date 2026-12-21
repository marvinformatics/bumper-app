package com.velo.bumperapp.model

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ScheduleTest {

  private val underTest = Schedule.new(ClockTime(9, 0))

  @Test
  fun givenANewSchedule_whenCreated_thenItCleansTheWholeHouseEveryDay() {
    assertThat(underTest.repeat).isEqualTo("1111111")
    assertThat(underTest.wholeHouse).isTrue()
    assertThat(underTest.ready()).isTrue()
  }

  @Test
  fun givenADay_whenToggled_thenOnlyThatFlagChanges() {
    assertThat(underTest.withDay(6, false).repeat).isEqualTo("1111110")
    assertThat(underTest.withDay(6, false).withDay(6, true).repeat).isEqualTo("1111111")
  }

  @Test
  fun givenNoDays_whenChecked_thenNotReady() {
    val none = (0 until Schedule.DAYS).fold(underTest) { s, day -> s.withDay(day, false) }

    assertThat(none.ready()).isFalse()
  }

  @Test
  fun givenRoomsWithNoneChosen_whenChecked_thenNotReady() {
    assertThat(underTest.cleaningRooms(emptyList()).ready()).isFalse()
    assertThat(underTest.cleaningRooms(listOf("5")).ready()).isTrue()
  }

  @Test
  fun givenOnlyRoomsTheMapDoesNotShow_whenChecked_thenNotReady() {
    val rooms = underTest.cleaningRooms(listOf("5", "9"))

    assertThat(rooms.ready(visible = listOf("1", "2"))).isFalse()
    assertThat(rooms.ready(visible = listOf("1", "9"))).isTrue()
  }

  @Test
  fun givenRoomsFromAMap_whenPicked_thenTheScheduleTakesThatMap() {
    assertThat(underTest.cleaningRooms(listOf("5"), map = "mid-2").mid).isEqualTo("mid-2")
  }

  @Test
  fun givenAnotherCleanType_whenChecked_thenReadyWithoutRooms() {
    assertThat(underTest.copy(type = "customArea").ready()).isTrue()
  }
}
