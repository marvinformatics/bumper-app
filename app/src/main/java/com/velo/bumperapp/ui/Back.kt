package com.velo.bumperapp.ui

/** What system Back undoes on the main screen; null lets the system close the app. */
enum class AppBack {
  CLOSE_ALERT,
  CANCEL_EDIT,
  HOME;

  companion object {
    fun of(
        configured: Boolean,
        editingConnection: Boolean,
        onHome: Boolean,
        alertShown: Boolean = false,
    ): AppBack? =
        when {
          alertShown -> CLOSE_ALERT
          !configured -> null
          editingConnection -> CANCEL_EDIT
          !onHome -> HOME
          else -> null
        }
  }
}

/** What system Back undoes on the map before the app-level steps; null passes Back on. */
enum class MapBack {
  CLEAR_SELECTION,
  CLEAR_RECTANGLE,
  CANCEL_ZONE_EDITS,
  ROOMS_MODE;

  companion object {
    fun of(
        inRoomsMode: Boolean,
        hasSelection: Boolean,
        hasRectangle: Boolean,
        hasZoneEdits: Boolean,
    ): MapBack? =
        when {
          inRoomsMode -> if (hasSelection) CLEAR_SELECTION else null
          hasRectangle -> CLEAR_RECTANGLE
          hasZoneEdits -> CANCEL_ZONE_EDITS
          else -> ROOMS_MODE
        }
  }
}
