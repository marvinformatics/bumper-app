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
  fun givenADraftOnTheMap_whenBack_thenTheDraftIsCleared() {
    assertThat(MapBack.of(hasDraft = true, inRoomsMode = true)).isEqualTo(MapBack.CLEAR_DRAFT)
    assertThat(MapBack.of(hasDraft = true, inRoomsMode = false)).isEqualTo(MapBack.CLEAR_DRAFT)
  }

  @Test
  fun givenAnotherModeWithNoDraft_whenBack_thenRoomsMode() {
    assertThat(MapBack.of(hasDraft = false, inRoomsMode = false)).isEqualTo(MapBack.ROOMS_MODE)
  }

  @Test
  fun givenRoomsModeWithNoDraft_whenBack_thenTheMapPassesItOn() {
    assertThat(MapBack.of(hasDraft = false, inRoomsMode = true)).isNull()
  }
}
