package com.velo.bumperapp.ui

/** What system Back undoes on the main screen; null lets the system close the app. */
enum class AppBack {
  CANCEL_EDIT,
  HOME;

  companion object {
    fun of(configured: Boolean, editingConnection: Boolean, onHome: Boolean): AppBack? =
        when {
          !configured -> null
          editingConnection -> CANCEL_EDIT
          !onHome -> HOME
          else -> null
        }
  }
}

/** What system Back undoes on the map before the app-level steps; null passes Back on. */
enum class MapBack {
  CLEAR_DRAFT,
  ROOMS_MODE;

  companion object {
    fun of(hasDraft: Boolean, inRoomsMode: Boolean): MapBack? =
        when {
          hasDraft -> CLEAR_DRAFT
          !inRoomsMode -> ROOMS_MODE
          else -> null
        }
  }
}
