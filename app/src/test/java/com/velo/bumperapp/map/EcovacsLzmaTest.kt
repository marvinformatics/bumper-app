package com.velo.bumperapp.map

import java.util.Base64
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.tukaani.xz.MemoryLimitException

class EcovacsLzmaTest {

  @Test
  fun givenEcovacsBlobOfAPiece_whenDecoded_thenGivesTheOriginalCells() {
    val piece = TestLzma.piece { row, col -> (row * 7 + col * 3) % 4 }

    val underTest = EcovacsLzma.decode(TestLzma.ecovacs(piece))

    assertThat(underTest).isEqualTo(piece)
  }

  @Test
  fun givenEcovacsBlob_whenInspected_thenHeaderIsPropsAndAFourByteSize() {
    val raw = Base64.getDecoder().decode(TestLzma.ecovacs(ByteArray(10_000)))

    val size =
        raw.copyOfRange(5, 9).foldIndexed(0) { i, acc, b ->
          acc or ((b.toInt() and 0xFF) shl (8 * i))
        }

    assertThat(size).isEqualTo(10_000)
  }

  @Test
  fun givenCompressedRoomOutline_whenDecoded_thenParsesToItsPoints() {
    val underTest =
        String(EcovacsLzma.decode(TestLzma.ecovacs("-1000,-2000;100,200".toByteArray())))

    assertThat(Geometry.parseRoom(underTest))
        .containsExactly(PointMm(-1000, -2000), PointMm(100, 200))
  }

  @Test
  fun givenBlobShorterThanTheHeader_whenDecoded_thenFailsNamingIt() {
    assertThatThrownBy { EcovacsLzma.decode("AAAA") }
        .isInstanceOf(IllegalArgumentException::class.java)
        .hasMessageContaining("no header")
  }

  @Test
  fun givenBlobLargerThanAPiece_whenDecoded_thenRejected() {
    assertThatThrownBy { EcovacsLzma.decode(TestLzma.ecovacs(ByteArray(10_001))) }
        .isInstanceOf(IllegalArgumentException::class.java)
        .hasMessageContaining("more than 10000 bytes")
  }

  @Test
  fun givenBlobWithALargerLimit_whenDecoded_thenAccepted() {
    val text = ByteArray(20_000) { '7'.code.toByte() }

    assertThat(EcovacsLzma.decode(TestLzma.ecovacs(text), maxBytes = 20_000)).isEqualTo(text)
  }

  @Test
  fun givenBlobThatNeedsAHugeDictionary_whenDecoded_thenRejectedForMemory() {
    val blob = TestLzma.ecovacs(ByteArray(100), dictionary = 8 shl 20)

    assertThatThrownBy { EcovacsLzma.decode(blob) }.isInstanceOf(MemoryLimitException::class.java)
  }
}
