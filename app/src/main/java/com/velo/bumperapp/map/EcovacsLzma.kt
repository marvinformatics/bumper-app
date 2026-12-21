package com.velo.bumperapp.map

import java.io.ByteArrayInputStream
import java.util.Base64
import org.tukaani.xz.LZMAInputStream

/**
 * Decodes the Base64 LZMA blobs Ecovacs robots send: an LZMA-alone stream whose size field has 4
 * bytes instead of 8, so it is padded to 8 before decoding.
 */
object EcovacsLzma {
  private const val PROPS = 5
  private const val SIZE = 4
  private const val MEMORY_LIMIT_KIB = 4 * 1024

  /** A map piece: 100 × 100 cells of one byte. */
  const val PIECE_BYTES = MapGrid.PIECE * MapGrid.PIECE

  /** Rejects a blob that needs more than 4 MiB to decode or decodes to more than `maxBytes`. */
  fun decode(base64: String, maxBytes: Int = PIECE_BYTES): ByteArray {
    val raw = Base64.getMimeDecoder().decode(base64)
    require(raw.size >= PROPS + SIZE) { "LZMA blob of ${raw.size} bytes has no header" }
    val header = PROPS + SIZE
    val stream = raw.copyOfRange(0, header) + ByteArray(SIZE) + raw.copyOfRange(header, raw.size)
    val out = ByteArray(maxBytes + 1)
    var length = 0
    LZMAInputStream(ByteArrayInputStream(stream), MEMORY_LIMIT_KIB).use { input ->
      while (length < out.size) {
        val read = input.read(out, length, out.size - length)
        if (read < 0) break
        length += read
      }
    }
    require(length <= maxBytes) { "LZMA blob decodes to more than $maxBytes bytes" }
    return out.copyOf(length)
  }
}
