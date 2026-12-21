package com.velo.bumperapp.map

import java.io.ByteArrayOutputStream
import java.util.Base64
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAOutputStream

/** Builds Ecovacs LZMA blobs: LZMA-alone with the 8-byte size field cut to 4 bytes. */
object TestLzma {
  fun ecovacs(data: ByteArray, dictionary: Int = 1 shl 18): String {
    val out = ByteArrayOutputStream()
    val options = LZMA2Options().apply { dictSize = dictionary }
    LZMAOutputStream(out, options, data.size.toLong()).use { it.write(data) }
    val alone = out.toByteArray()
    return Base64.getEncoder()
        .encodeToString(alone.copyOfRange(0, 9) + alone.copyOfRange(13, alone.size))
  }

  fun piece(value: (row: Int, col: Int) -> Int) =
      ByteArray(MapGrid.PIECE * MapGrid.PIECE) {
        value(it / MapGrid.PIECE, it % MapGrid.PIECE).toByte()
      }
}
