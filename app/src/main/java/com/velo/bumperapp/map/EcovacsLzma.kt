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

  fun decode(base64: String): ByteArray {
    val raw = Base64.getMimeDecoder().decode(base64)
    require(raw.size >= PROPS + SIZE) { "LZMA blob of ${raw.size} bytes has no header" }
    val header = PROPS + SIZE
    val stream = raw.copyOfRange(0, header) + ByteArray(SIZE) + raw.copyOfRange(header, raw.size)
    return LZMAInputStream(ByteArrayInputStream(stream)).use { it.readBytes() }
  }
}
