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

  private suspend fun Robot.edit(stored: JsonObject, change: Schedule.() -> Schedule) {
    val original = parsed(stored)
    editSchedule(original, original.change())
  }

  @Test
  fun givenANewSchedule_whenAdded_thenSendsAddWithANewSidForTheMapInUse() =
      runBlocking<Unit> {
        val fake = robotWith()
        val underTest = robot(fake)

        underTest.addSchedule(Schedule.new(ClockTime(9, 30)).withDay(0, false))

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
  fun givenANewScheduleForRooms_whenAdded_thenThePlanHasTheShapeTheRobotStores() =
      runBlocking<Unit> {
        val fake = robotWith()
        val underTest = robot(fake)

        underTest.addSchedule(Schedule.new(ClockTime(9, 30)).cleaningRooms(listOf("6", "1")))

        assertThat(planOf(sent(fake)))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan",
                      "content":{"type":"spotArea","value":"6,1","subtype":"0","areaName":""}}"""
                )
            )
      }

  @Test
  fun givenRoomsPickedOnAMap_whenAdded_thenTheScheduleIsForThatMap() =
      runBlocking<Unit> {
        val fake = robotWith()
        val underTest = robot(fake)

        underTest.addSchedule(
            Schedule.new(ClockTime(9, 30)).cleaningRooms(listOf("6"), map = "mid-shown")
        )

        assertThat(sent(fake).get("mid").asString).isEqualTo("mid-shown")
      }

  @Test
  fun givenOnlyTheTimeEdited_whenSaved_thenEveryOtherFieldIsSentAsTheRobotStoredIt() =
      runBlocking<Unit> {
        val fake = robotWith(stored())
        val underTest = robot(fake)

        underTest.edit(stored()) { copy(time = ClockTime(22, 5)) }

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
        val underTest = robot(fake)

        underTest.edit(stored()) { copy(enabled = false) }

        val expected =
            stored().apply {
              addProperty("act", "mod")
              addProperty("enable", 0)
            }
        assertThat(sent(fake)).isEqualTo(expected)
      }

  @Test
  fun givenOnlyTheDaysEdited_whenSaved_thenOnlyRepeatChanges() =
      runBlocking<Unit> {
        val rooms = stored("""{"router":"plan","content":{"type":"spotArea","value":"4"}}""")
        val fake = robotWith(rooms)
        val underTest = robot(fake)

        underTest.edit(rooms) { withDay(0, false) }

        val expected =
            rooms.deepCopy().apply {
              addProperty("act", "mod")
              addProperty("repeat", "0111111")
            }
        assertThat(sent(fake)).isEqualTo(expected)
      }

  @Test
  fun givenAStoredScheduleWithoutContent_whenRoomsAreSaved_thenTheContentIsCreated() =
      runBlocking<Unit> {
        val bare = stored().apply { remove("content") }
        val fake = robotWith(bare)
        val underTest = robot(fake)

        underTest.edit(bare) { cleaningRooms(listOf("3")) }

        val content = sent(fake).getAsJsonObject("content")
        assertThat(content.get("name").asString).isEqualTo("clean")
        assertThat(JsonParser.parseString(content.get("jsonStr").asString))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan",
                      "content":{"type":"spotArea","value":"3","subtype":"0","areaName":""}}"""
                )
            )
      }

  @Test
  fun givenAStoredContentThatIsNotAnObject_whenRoomsAreSaved_thenItIsReplaced() =
      runBlocking<Unit> {
        val odd = stored().apply { addProperty("content", "clean") }
        val fake = robotWith(odd)
        val underTest = robot(fake)

        underTest.edit(odd) { cleaningRooms(listOf("3")) }

        assertThat(sent(fake).getAsJsonObject("content").get("name").asString).isEqualTo("clean")
      }

  @Test
  fun givenTheRobotChangedSinceTheAppReadIt_whenOnlyTheTimeIsSaved_thenThoseChangesStay() =
      runBlocking<Unit> {
        val changedElsewhere =
            stored().apply {
              addProperty("enable", 0)
              addProperty("repeat", "0000011")
            }
        val fake = robotWith(changedElsewhere)
        val underTest = robot(fake)
        val original = parsed(stored())

        underTest.editSchedule(original, original.copy(time = ClockTime(22, 5)))

        val expected =
            changedElsewhere.deepCopy().apply {
              addProperty("act", "mod")
              addProperty("hour", 22)
              addProperty("minute", 5)
            }
        assertThat(sent(fake)).isEqualTo(expected)
      }

  @Test
  fun givenTheRoomsEdited_whenSaved_thenThePlanKeepsTheKeysTheAppDoesNotKnow() =
      runBlocking<Unit> {
        val plan =
            """{"router":"plan","bdTaskID":"7",
              "content":{"type":"spotArea","value":"5","subtype":"1","areaName":"Den"}}"""
        val fake = robotWith(stored(plan))
        val underTest = robot(fake)

        underTest.edit(stored(plan)) { cleaningRooms(listOf("5", "7")) }

        assertThat(planOf(sent(fake)))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan","bdTaskID":"7",
                      "content":{"type":"spotArea","value":"5,7","subtype":"1","areaName":"Den"}}"""
                )
            )
      }

  @Test
  fun givenTheWholeHouseSwitchedToRooms_whenSaved_thenThePlanGetsTheRoomShape() =
      runBlocking<Unit> {
        val fake = robotWith(stored())
        val underTest = robot(fake)

        underTest.edit(stored()) { cleaningRooms(listOf("3")) }

        assertThat(planOf(sent(fake)))
            .isEqualTo(
                JsonParser.parseString(
                    """{"router":"plan",
                      "content":{"type":"spotArea","value":"3","subtype":"0","areaName":""}}"""
                )
            )
      }

  @Test
  fun givenRoomsSwitchedToTheWholeHouse_whenSaved_thenTheRoomKeysAreDropped() =
      runBlocking<Unit> {
        val rooms =
            stored(
                """{"router":"plan",
                  "content":{"type":"spotArea","value":"5","subtype":"0","areaName":""}}"""
            )
        val fake = robotWith(rooms)
        val underTest = robot(fake)

        underTest.edit(rooms) { cleaningWholeHouse() }

        assertThat(planOf(sent(fake)))
            .isEqualTo(JsonParser.parseString("""{"router":"plan","content":{"type":"auto"}}"""))
      }

  @Test
  fun givenAScheduleTheRobotNoLongerHas_whenEdited_thenFailsAsGoneWithoutSending() =
      runBlocking<Unit> {
        val fake = robotWith(stored())
        val underTest = robot(fake)
        val schedule = parsed(stored()).copy(sid = "17000000000099")

        assertThatThrownBy {
              runBlocking { underTest.editSchedule(schedule, schedule.copy(enabled = false)) }
            }
            .isInstanceOfSatisfying(BumperException::class.java) {
              assertThat(it.reason).isEqualTo(BumperException.Reason.ScheduleGone)
            }
        assertThat(fake.commands.map { it.get("cmdName").asString }).doesNotContain("setSched_V2")
      }

  @Test
  fun givenNoMapYet_whenAdded_thenFailsAsNoMapWithoutSending() =
      runBlocking<Unit> {
        val fake = FakeBumper { name, _ ->
          if (name == "getCachedMapInfo") FakeBumper.ok("""{"info":[]}""") else FakeBumper.ok("{}")
        }
        val underTest = robot(fake)

        assertThatThrownBy {
              runBlocking { underTest.addSchedule(Schedule.new(ClockTime(9, 0))) }
            }
            .isInstanceOfSatisfying(BumperException::class.java) {
              assertThat(it.reason).isEqualTo(BumperException.Reason.NoMap)
            }
        assertThat(fake.commands.map { it.get("cmdName").asString }).doesNotContain("setSched_V2")
      }

  @Test
  fun givenASid_whenDeleted_thenSendsDelWithOnlyTheSid() =
      runBlocking<Unit> {
        val fake = robotWith(stored())
        val underTest = robot(fake)

        underTest.deleteSchedule(SID)

        assertThat(sent(fake)).isEqualTo(JsonParser.parseString("""{"act":"del","sid":"$SID"}"""))
      }

  private companion object {
    const val SID = "17000000000010"
    const val NEW_SID = "17000000000020"
  }
}
