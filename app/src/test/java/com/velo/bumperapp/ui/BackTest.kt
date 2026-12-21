package com.velo.bumperapp.ui

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class BackTest {
  @Test
  fun givenEditingTheConnectionOfAConfiguredDevice_whenBack_thenTheEditIsCancelled() {
    assertThat(AppBack.of(configured = true, editingConnection = true, onHome = false))
        .isEqualTo(AppBack.CANCEL_EDIT)
    assertThat(AppBack.of(configured = true, editingConnection = true, onHome = true))
        .isEqualTo(AppBack.CANCEL_EDIT)
  }

  @Test
  fun givenNoDeviceYet_whenBackOnTheConnectionScreen_thenTheSystemClosesTheApp() {
    assertThat(AppBack.of(configured = false, editingConnection = true, onHome = true)).isNull()
  }

  @Test
  fun givenMapOrSettings_whenBack_thenHome() {
    assertThat(AppBack.of(configured = true, editingConnection = false, onHome = false))
        .isEqualTo(AppBack.HOME)
  }

  @Test
  fun givenHome_whenBack_thenTheSystemClosesTheApp() {
    assertThat(AppBack.of(configured = true, editingConnection = false, onHome = true)).isNull()
  }

  @Test
  fun givenRoomsModeWithASelection_whenBack_thenTheSelectionIsCleared() {
    assertThat(
            MapBack.of(
                inRoomsMode = true,
                hasSelection = true,
                hasRectangle = false,
                hasZoneEdits = false,
            )
        )
        .isEqualTo(MapBack.CLEAR_SELECTION)
  }

  @Test
  fun givenADrawnRectangle_whenBack_thenTheRectangleIsCleared() {
    assertThat(
            MapBack.of(
                inRoomsMode = false,
                hasSelection = false,
                hasRectangle = true,
                hasZoneEdits = true,
            )
        )
        .isEqualTo(MapBack.CLEAR_RECTANGLE)
  }

  @Test
  fun givenASelectionMadeInRooms_whenBackInAnotherMode_thenRoomsModeAndTheSelectionStays() {
    assertThat(
            MapBack.of(
                inRoomsMode = false,
                hasSelection = true,
                hasRectangle = false,
                hasZoneEdits = false,
            )
        )
        .isEqualTo(MapBack.ROOMS_MODE)
  }

  @Test
  fun givenAnotherModeWithNoRectangle_whenBack_thenRoomsMode() {
    assertThat(
            MapBack.of(
                inRoomsMode = false,
                hasSelection = false,
                hasRectangle = false,
                hasZoneEdits = false,
            )
        )
        .isEqualTo(MapBack.ROOMS_MODE)
  }

  @Test
  fun givenUnsavedNoGoEdits_whenBack_thenTheEditsAreCancelledBeforeLeavingTheMode() {
    assertThat(MapBack.of(false, hasSelection = true, hasRectangle = false, hasZoneEdits = true))
        .isEqualTo(MapBack.CANCEL_ZONE_EDITS)
    assertThat(MapBack.of(false, hasSelection = false, hasRectangle = false, hasZoneEdits = false))
        .isEqualTo(MapBack.ROOMS_MODE)
  }

  @Test
  fun givenRoomsModeWithNoSelection_whenBack_thenTheMapPassesItOn() {
    assertThat(
            MapBack.of(
                inRoomsMode = true,
                hasSelection = false,
                hasRectangle = false,
                hasZoneEdits = false,
            )
        )
        .isNull()
  }
}
