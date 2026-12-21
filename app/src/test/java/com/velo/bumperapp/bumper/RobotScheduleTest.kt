package com.velo.bumperapp.bumper

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Schedule
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

class RobotScheduleTest {

  private fun stored(plan: String = """{"router":"plan","content":{"type":"auto"}}""") =
      JsonObject().apply {
        addProperty("enable", 1)
        addProperty("trigger", "app")
        addProperty("sid", SID)
        addProperty("state", 0)
        addProperty("repeat", "1111111")
        addProperty("hour", 3)
        addProperty("minute", 15)
        addProperty("mid", "123456789")
        addProperty("mapNickName", "Map1")
        addProperty("index", 1)
        add(
            "content",
            JsonObject().apply {
              addProperty("name", "clean")
              addProperty("jsonStr", plan)
            },
        )
      }

  private fun robotWith(vararg schedules: JsonObject) = FakeBumper { name, data ->
    when (name) {
      "getSched_V2" -> FakeBumper.ok(schedules.joinToString(",", "[", "]"))
      "setSched_V2" -> FakeBumper.ok("{}")
      else -> FakeBumper.map(name, data)?.let { FakeBumper.ok(it) } ?: (404 to "")
    }
  }

  private fun robot(fake: FakeBumper) =
      Robot(fake.client(), FakeBumper.DEVICE, Dispatchers.Unconfined, newSid = { NEW_SID })

  private fun sent(fake: FakeBumper): JsonObject =
      fake.commands
          .single { it.get("cmdName").asString == "setSched_V2" }
          .getAsJsonObject("payload")
          .getAsJsonObject("body")
          .getAsJsonObject("data")

  private fun planOf(data: JsonObject) =
      JsonParser.parseString(data.getAsJsonObject("content").get("jsonStr").asString)

  private fun parsed(stored: JsonObject) =
      Responses.schedules(JsonArray().apply { add(stored) }).single()

  @Test
  fun givenANewSchedule_whenAdded_thenSendsAddWithANewSidForTheMapInUse() =
      runBlocking<Unit> {
        val fake = robotWith()

        robot(fake).addSchedule(Schedule.new(ClockTime(9, 30)).withDay(0, false))

        assertThat(sent(fake))
            .isEqualTo(
                JsonParser.parseString(
                    """{"act":"add","sid":"$NEW_SID","mid":"mid-1","trigger":"app","state":0,
                      "content":{"name":"clean",
                        "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"},
                      "enable":1,"repeat":"0111111","hour":9,"minute":30}"""
                )
            )
      }

  @Test
  fun givenANewScheduleForRooms_whenAdded_thenThePlanNamesTheRooms() =
      runBlocking<Unit> {
        val fake = robotWith()

        robot(fake).addSchedule(Schedule.new(ClockTime(9, 30)).cleaningRooms(listOf("6", "1")))

        assertThat(planOf(sent(fake)))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan","content":{"type":"spotArea","value":"6,1"}}"""
                )
            )
      }

  @Test
  fun givenOnlyTheTimeEdited_whenSaved_thenEveryOtherFieldIsSentAsTheRobotStoredIt() =
      runBlocking<Unit> {
        val fake = robotWith(stored())

        robot(fake).editSchedule(parsed(stored()).copy(time = ClockTime(22, 5)))

        val expected =
            stored().apply {
              addProperty("act", "mod")
              addProperty("hour", 22)
              addProperty("minute", 5)
            }
        assertThat(sent(fake)).isEqualTo(expected)
      }

  @Test
  fun givenAScheduleTurnedOff_whenSaved_thenOnlyEnableChanges() =
      runBlocking<Unit> {
        val fake = robotWith(stored())

        robot(fake).editSchedule(parsed(stored()).copy(enabled = false))

        val expected =
            stored().apply {
              addProperty("act", "mod")
              addProperty("enable", 0)
            }
        assertThat(sent(fake)).isEqualTo(expected)
      }

  @Test
  fun givenTheRoomsEdited_whenSaved_thenThePlanKeepsTheKeysTheAppDoesNotKnow() =
      runBlocking<Unit> {
        val plan =
            """{"router":"plan","content":{"type":"spotArea","value":"5","subtype":"0","areaName":""}}"""
        val fake = robotWith(stored(plan))

        robot(fake).editSchedule(parsed(stored(plan)).cleaningRooms(listOf("5", "7")))

        assertThat(planOf(sent(fake)))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan","content":{"type":"spotArea","value":"5,7","subtype":"0","areaName":""}}"""
                )
            )
      }

  @Test
  fun givenRoomsSwitchedToTheWholeHouse_whenSaved_thenTheRoomListIsDropped() =
      runBlocking<Unit> {
        val rooms = stored("""{"router":"plan","content":{"type":"spotArea","value":"5"}}""")
        val fake = robotWith(rooms)

        robot(fake).editSchedule(parsed(rooms).cleaningWholeHouse())

        assertThat(planOf(sent(fake)))
            .isEqualTo(JsonParser.parseString("""{"router":"plan","content":{"type":"auto"}}"""))
      }

  @Test
  fun givenAScheduleTheRobotNoLongerHas_whenEdited_thenFailsWithoutSending() =
      runBlocking<Unit> {
        val fake = robotWith(stored())
        val schedule = parsed(stored()).copy(sid = "17000000000099")

        assertThatThrownBy { runBlocking { robot(fake).editSchedule(schedule) } }
            .isInstanceOf(BumperException::class.java)
        assertThat(fake.commands.map { it.get("cmdName").asString }).doesNotContain("setSched_V2")
      }

  @Test
  fun givenNoMapYet_whenAdded_thenFailsWithoutSending() =
      runBlocking<Unit> {
        val fake = FakeBumper { name, _ ->
          if (name == "getCachedMapInfo") FakeBumper.ok("""{"info":[]}""") else FakeBumper.ok("{}")
        }

        assertThatThrownBy {
              runBlocking { robot(fake).addSchedule(Schedule.new(ClockTime(9, 0))) }
            }
            .isInstanceOf(BumperException::class.java)
        assertThat(fake.commands.map { it.get("cmdName").asString }).doesNotContain("setSched_V2")
      }

  @Test
  fun givenASid_whenDeleted_thenSendsDelWithOnlyTheSid() =
      runBlocking<Unit> {
        val fake = robotWith(stored())

        robot(fake).deleteSchedule(SID)

        assertThat(sent(fake)).isEqualTo(JsonParser.parseString("""{"act":"del","sid":"$SID"}"""))
      }

  private companion object {
    const val SID = "17000000000010"
    const val NEW_SID = "17000000000020"
  }
}
