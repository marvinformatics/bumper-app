package com.velo.bumperapp.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.velo.bumperapp.bumper.BumperClient
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.store.AppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Keeps the [Session] alive across configuration changes, wired to Bumper and app storage. */
class AppViewModel(app: Application) : AndroidViewModel(app) {
  val session =
      Session(
          scope = viewModelScope,
          io = Dispatchers.IO,
          store = AppStore(app),
          devices = { BumperClient(it).devices() },
          robotFor = { server, device -> Robot(BumperClient(server), device) },
          render = { withContext(Dispatchers.Default) { render(it) } },
      )

  init {
    session.start()
  }

  private fun render(map: RobotMap): MapUi? {
    val frame = map.grid.frame() ?: return null
    val pixels = map.grid.pixels(frame, PALETTE, UNKNOWN_CELL)
    val bitmap = Bitmap.createBitmap(pixels, frame.width, frame.height, Bitmap.Config.ARGB_8888)
    return MapUi(map, frame, bitmap.asImageBitmap())
  }

  private companion object {
    const val UNKNOWN_CELL = 0xFFFF00FF.toInt()
    val PALETTE =
        IntArray(4).also {
          it[MapGrid.EMPTY] = 0x00000000
          it[MapGrid.FLOOR] = 0xFFD6E2F0.toInt()
          it[MapGrid.WALL] = 0xFF3C4048.toInt()
          it[MapGrid.CARPET] = 0xFFAA8CC8.toInt()
        }
  }
}
