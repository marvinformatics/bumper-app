package com.velo.bumperapp.map

/** The map's colours as ARGB, shared by the map screen and the alert pictures. */
object MapColors {
  const val UNKNOWN_CELL = 0xFFFF00FF.toInt()
  const val ROBOT = 0xFF1F5FBF.toInt()
  const val DOCK = 0xFF2CA02C.toInt()
  const val TRAIL = 0xB31F5FBF.toInt()

  val CELLS =
      IntArray(4).also {
        it[MapGrid.EMPTY] = 0x00000000
        it[MapGrid.FLOOR] = 0xFFD6E2F0.toInt()
        it[MapGrid.WALL] = 0xFF3C4048.toInt()
        it[MapGrid.CARPET] = 0xFFAA8CC8.toInt()
      }

  val ROOMS =
      longArrayOf(
              0xFF4E79A7,
              0xFFF28E2B,
              0xFF59A14F,
              0xFFB07AA1,
              0xFFEDC948,
              0xFF76B7B2,
              0xFFFF9DA7,
              0xFF9C755F,
          )
          .map { it.toInt() }

  fun room(room: Room, index: Int) =
      ROOMS[room.mssid.toIntOrNull()?.mod(ROOMS.size) ?: (index % ROOMS.size)]
}
