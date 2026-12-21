package com.velo.bumperapp.bumper

import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.TestLzma
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Dnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class RobotTest {

  private fun robot(fake: FakeBumper) =
      Robot(fake.client(), FakeBumper.DEVICE, Dispatchers.Unconfined)

  private fun data(fake: FakeBumper, name: String) =
      fake.commands
          .single { it.get("cmdName").asString == name }
          .getAsJsonObject("payload")
          .getAsJsonObject("body")
          .get("data")

  @Test
  fun givenRooms_whenCleaned_thenSendsSpotAreaWithTheMssids() =
      runBlocking<Unit> {
        val fake = FakeBumper { _, _ -> FakeBumper.ok("{}") }

        robot(fake).cleanRooms(listOf("6", "1"))

        assertThat(data(fake, "clean_V2").toString())
            .isEqualTo("""{"act":"start","content":{"type":"spotArea","value":"6,1"}}""")
      }

  @Test
  fun givenRectangle_whenZoneCleaned_thenSendsCustomArea() =
      runBlocking<Unit> {
        val fake = FakeBumper { _, _ -> FakeBumper.ok("{}") }

        robot(fake).cleanZone(PointMm(100, 200), PointMm(-300, 400))

        assertThat(data(fake, "clean_V2").toString())
            .isEqualTo(
                """{"act":"start","content":{"type":"customArea","value":"-300,200,100,400;"}}"""
            )
      }

  @Test
  fun givenDnd_whenSet_thenTimesUseTheRobotsFormat() =
      runBlocking<Unit> {
        val fake = FakeBumper { _, _ -> FakeBumper.ok("{}") }

        robot(fake).setDnd(Dnd(true, ClockTime(22, 0), ClockTime(8, 5)))

        assertThat(data(fake, "setBlock").toString())
            .isEqualTo("""{"enable":1,"start":"22:0","end":"8:5"}""")
      }

  @Test
  fun givenNoGoZone_whenAdded_thenSendsTheFourCornersAndGivesTheNewId() =
      runBlocking<Unit> {
        val fake = FakeBumper { _, _ -> FakeBumper.ok("""{"mssid":"3"}""") }

        val underTest = robot(fake).addNoGoZone("mid-1", MmRect(0, 0, 1000, 500))

        assertThat(underTest).isEqualTo("3")
        assertThat(data(fake, "setMapSubSet").toString())
            .isEqualTo(
                """{"act":"add","mid":"mid-1","type":"vw","value":"[0,0,0,500,1000,500,1000,0]"}"""
            )
      }

  @Test
  fun givenAnAddAnsweredWithoutAnId_whenAdded_thenTheIdIsNull() =
      runBlocking<Unit> {
        val fake = FakeBumper { _, _ -> FakeBumper.ok("null") }

        assertThat(robot(fake).addNoGoZone("mid-1", MmRect(0, 0, 1000, 500))).isNull()
      }

  @Test
  fun givenRobotThatRefusesOptionalReads_whenStatusRead_thenOnlyTheCleanStateIsNeeded() =
      runBlocking<Unit> {
        val fake = FakeBumper { name, _ ->
          if (name == "getCleanInfo_V2") FakeBumper.ok("""{"state":"goCharging"}""")
          else 200 to """{"ret":"fail","debug":"unsupported"}"""
        }

        val underTest = robot(fake).status()

        assertThat(underTest.activity).isEqualTo(Activity.RETURNING)
        assertThat(underTest.battery).isNull()
      }

  @Test
  fun givenMapWithTwoPieces_whenRead_thenSkipsEmptyPiecesAndAssemblesTheGrid() =
      runBlocking<Unit> {
        val crcs =
            List(64) { if (it == 27 || it == 36) "42" else Robot.EMPTY_PIECE }.joinToString(",")
        val room = TestLzma.ecovacs("-500,-500;500,-500;500,500;-500,500".toByteArray())
        val fake = FakeBumper { name, data ->
          when (name) {
            "getCachedMapInfo" ->
                FakeBumper.ok("""{"info":[{"mid":"9","using":0},{"mid":"mid-1","using":1}]}""")
            "getMajorMap" -> FakeBumper.ok("""{"value":"$crcs"}""")
            "getMinorMap" -> {
              val index = data.get("pieceIndex").asInt
              val piece = TestLzma.piece { _, _ ->
                if (index == 27) MapGrid.FLOOR else MapGrid.WALL
              }
              FakeBumper.ok("""{"pieceValue":"${TestLzma.ecovacs(piece)}"}""")
            }
            "getMapSet" ->
                if (data.get("type").asString == "ar") {
                  FakeBumper.ok("""{"msid":"77","subsets":[{"mssid":"4"}]}""")
                } else {
                  FakeBumper.ok("""{"subsets":[{"mssid":"0"}]}""")
                }
            "getMapSubSet" ->
                if (data.get("type").asString == "ar") {
                  FakeBumper.ok("""{"compress":1,"center":"0,0","value":"$room"}""")
                } else {
                  FakeBumper.ok("""{"value":"[0,0,0,100,100,100,100,0]"}""")
                }
            "getPos_V2" ->
                FakeBumper.ok(
                    """{"deebotPos":{"x":10,"y":20,"invalid":0},"chargePos":[{"x":0,"y":0,"invalid":0}]}"""
                )
            else -> 404 to ""
          }
        }

        val underTest = robot(fake).map()!!

        assertThat(underTest.mid).isEqualTo("mid-1")
        assertThat(underTest.grid[350, 350]).isEqualTo(MapGrid.FLOOR)
        assertThat(underTest.grid[450, 450]).isEqualTo(MapGrid.WALL)
        assertThat(underTest.grid[250, 250]).isEqualTo(MapGrid.EMPTY)
        assertThat(fake.commands.count { it.get("cmdName").asString == "getMinorMap" }).isEqualTo(2)
        assertThat(underTest.rooms.single().polygon).hasSize(4)
        assertThat(underTest.rooms.single().mssid).isEqualTo("4")
        assertThat(
                fake.commands
                    .filter { it.get("cmdName").asString == "getMapSubSet" }
                    .map {
                      it.getAsJsonObject("payload").getAsJsonObject("body").get("data").toString()
                    }
            )
            .containsExactlyInAnyOrder(
                """{"mid":"mid-1","mssid":"4","type":"ar","msid":"77"}""",
                """{"mid":"mid-1","mssid":"0","type":"vw"}""",
            )
        assertThat(underTest.zones.single().polygon).hasSize(4)
        assertThat(underTest.positions.robot).isEqualTo(PointMm(10, 20))
        assertThat(underTest.positions.dock).isEqualTo(PointMm(0, 0))
      }
}
