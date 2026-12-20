package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.TestLzma
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class MalformedResponseTest {

  private fun robot(answer: (String, JsonObject) -> Pair<Int, String>) =
      Robot(FakeBumper(answer).client(), FakeBumper.DEVICE, Dispatchers.Unconfined)

  /** A one-piece map with one room and no no-go zones; `override` replaces single answers. */
  private fun map(override: (String, JsonObject) -> String?): Robot = robot { name, data ->
    val replaced = override(name, data)
    if (replaced != null) return@robot FakeBumper.ok(replaced)
    val piece = TestLzma.ecovacs(TestLzma.piece { _, _ -> MapGrid.FLOOR })
    val crcs = List(64) { if (it == 0) "42" else Robot.EMPTY_PIECE }.joinToString(",")
    FakeBumper.ok(
        when (name) {
          "getCachedMapInfo" -> """{"info":[{"mid":"mid-1","using":1}]}"""
          "getMajorMap" -> """{"value":"$crcs"}"""
          "getMinorMap" -> """{"pieceValue":"$piece"}"""
          "getMapSet" -> """{"subsets":[{"mssid":"1"}]}"""
          "getMapSubSet" ->
              if (data.get("type").asString == "ar") """{"value":"0,0;1000,0;1000,1000"}"""
              else """{"value":"[0,0,0,100,100,100,100,0]"}"""
          "getPos_V2" -> """{"deebotPos":{"invalid":1},"chargePos":[]}"""
          else -> "{}"
        }
    )
  }

  private fun assertBadResponse(block: suspend () -> Unit) {
    assertThatThrownBy { runBlocking { block() } }
        .isInstanceOfSatisfying(BumperException::class.java) {
          assertThat(it.reason).isInstanceOf(Reason.BadResponse::class.java)
        }
  }

  @Test
  fun givenTheFakeMap_whenRead_thenItIsWellFormed() =
      runBlocking<Unit> {
        val underTest = map { _, _ -> null }.map()!!

        assertThat(underTest.rooms).hasSize(1)
        assertThat(underTest.zones).hasSize(1)
      }

  @Test
  fun givenErrorCodesThatAreNotNumbers_whenStatusRead_thenBadResponse() {
    val robot = robot { name, _ ->
      when (name) {
        "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
        "getError" -> FakeBumper.ok("""{"code":[{},null]}""")
        else -> FakeBumper.ok("{}")
      }
    }

    assertBadResponse { robot.status() }
  }

  @Test
  fun givenMapListThatIsNotAnArray_whenMapRead_thenBadResponse() {
    assertBadResponse {
      map { name, _ -> """{"info":"mid-1"}""".takeIf { name == "getCachedMapInfo" } }.map()
    }
  }

  @Test
  fun givenMapListOfNumbers_whenMapRead_thenBadResponse() {
    assertBadResponse {
      map { name, _ -> """{"info":[1]}""".takeIf { name == "getCachedMapInfo" } }.map()
    }
  }

  @Test
  fun givenSubsetsOfNumbers_whenMapRead_thenBadResponse() {
    assertBadResponse {
      map { name, _ -> """{"subsets":[1]}""".takeIf { name == "getMapSet" } }.map()
    }
  }

  @Test
  fun givenRoomWithNoOutlineAndNoCentre_whenMapRead_thenBadResponse() {
    assertBadResponse {
      map { name, data ->
        """{"value":""}""".takeIf { name == "getMapSubSet" && data.get("type").asString == "ar" }
      }
          .map()
    }
  }

  @Test
  fun givenPieceLargerThan100By100_whenMapRead_thenBadResponse() {
    val tooLarge = TestLzma.ecovacs(ByteArray(10_001))

    assertBadResponse {
      map { name, _ -> """{"pieceValue":"$tooLarge"}""".takeIf { name == "getMinorMap" } }.map()
    }
  }

  @Test
  fun givenPieceThatIsNotLzma_whenMapRead_thenBadResponse() {
    val raw = Base64.getDecoder().decode(TestLzma.ecovacs(ByteArray(10_000)))
    raw.fill(0x7F, fromIndex = 9)
    val corrupt = Base64.getEncoder().encodeToString(raw)

    assertBadResponse {
      map { name, _ -> """{"pieceValue":"$corrupt"}""".takeIf { name == "getMinorMap" } }.map()
    }
  }
}
