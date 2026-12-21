package com.velo.bumperapp.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test

/**
 * The schedule list and editor on the Settings tab, against a robot with a whole-home schedule on
 * the shown map and a room schedule on another map. The fake answers on IO threads, so what a test
 * changes in it is volatile; a gate holds writes until the test opens it.
 */
class ScheduleEditingTest : AppTest() {
  @Volatile private var schedules = listOf(STORED, ELSEWHERE)
  @Volatile private var writesFail = false
  @Volatile private var hasMap = true
  @Volatile private var writeGate: CountDownLatch? = null

  override val robot = FakeBumper { name, data ->
    when {
      name == "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      name == "getSched_V2" -> read()
      name == "setSched_V2" -> write()
      name == "getCachedMapInfo" && !hasMap -> FakeBumper.ok("""{"info":[]}""")
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

  private fun read() = FakeBumper.ok(schedules.joinToString(",", "[", "]"))

  private fun write(): Pair<Int, String> {
    writeGate?.await(GATE_SECONDS, TimeUnit.SECONDS)
    return if (writesFail) FAILED else FakeBumper.ok("{}")
  }

  @Before
  fun openSettings() {
    text(R.string.tab_settings).performClick()
    waitFor(row("03:15"))
  }

  @After
  fun openTheGate() {
    writeGate?.countDown()
  }

  private fun row(time: String) = "$time · ${activity.getString(R.string.clean_type_auto)}"

  private fun open(time: String) = compose.onNodeWithText(time, substring = true).performClick()

  private fun writes() = robot.commands.count { it.get("cmdName").asString == "setSched_V2" }

  private fun reloadWith(vararg stored: String) {
    schedules = stored.toList()
    text(R.string.tab_home).performClick()
    text(R.string.tab_settings).performClick()
    val time = JsonParser.parseString(stored.first()).asJsonObject
    waitUntil { shown("%02d:%02d".format(time.get("hour").asInt, time.get("minute").asInt)) }
  }

  private fun shown(part: String) =
      compose.onAllNodesWithText(part, substring = true).fetchSemanticsNodes().isNotEmpty()

  @Test
  fun givenTheSchedulesSwitch_whenTurnedOff_thenTheRobotGetsTheScheduleWithEnableOff() {
    compose.onAllNodes(isToggleable()).onFirst().performClick()

    val expected =
        JsonParser.parseString(STORED).asJsonObject.apply {
          addProperty("act", "mod")
          addProperty("enable", 0)
        }
    assertThat(sent()).isEqualTo(expected)
  }

  @Test
  fun givenAddSchedule_whenSavedAsOffered_thenTheRobotGetsANewWholeHouseScheduleEveryDay() {
    text(R.string.schedule_add).performClick()
    text(R.string.schedule_save).performClick()

    val sent = sent()
    assertThat(sent.get("act").asString).isEqualTo("add")
    assertThat(sent.get("mid").asString).isEqualTo("mid-1")
    assertThat(sent.get("repeat").asString).isEqualTo("1111111")
    assertThat(sent.get("enable").asInt).isEqualTo(1)
    assertThat(sent.get("hour").asInt).isEqualTo(9)
  }

  @Test
  fun givenAddSchedule_whenSundayIsTurnedOff_thenTheFirstFlagIsOff() {
    text(R.string.schedule_add).performClick()
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()

    assertThat(sent().get("repeat").asString).isEqualTo("0111111")
  }

  @Test
  fun givenAddSchedule_whenARoomIsPicked_thenTheRobotGetsANewRoomScheduleOnTheShownMap() {
    text(R.string.schedule_add).performClick()
    val room = activity.getString(R.string.map_room_default, "1")
    waitUntil {
      SemanticsProperties.Disabled !in text(R.string.clean_type_rooms).fetchSemanticsNode().config
    }
    text(R.string.clean_type_rooms).performClick()
    waitFor(room)
    compose.onNodeWithText(room).performClick()
    text(R.string.schedule_save).performClick()

    val sent = sent()
    assertThat(sent.get("act").asString).isEqualTo("add")
    assertThat(sent.get("mid").asString).isEqualTo("mid-1")
    assertThat(JsonParser.parseString(sent.getAsJsonObject("content").get("jsonStr").asString))
        .isEqualTo(
            JsonParser.parseString(
                """{"router":"plan",
                  "content":{"type":"spotArea","value":"1","subtype":"0","areaName":""}}"""
            )
        )
  }

  @Test
  fun givenTheSchedule_whenSwitchedToARoom_thenThePlanNamesItInTheStoredShape() {
    open("03:15")
    val room = activity.getString(R.string.map_room_default, "1")
    waitUntil {
      SemanticsProperties.Disabled !in text(R.string.clean_type_rooms).fetchSemanticsNode().config
    }
    text(R.string.clean_type_rooms).performClick()
    waitFor(room)
    compose.onNodeWithText(room).performClick()
    text(R.string.schedule_save).performClick()

    val plan = JsonParser.parseString(sent().getAsJsonObject("content").get("jsonStr").asString)
    assertThat(plan)
        .isEqualTo(
            JsonParser.parseString(
                """{"router":"plan",
                  "content":{"type":"spotArea","value":"1","subtype":"0","areaName":""}}"""
            )
        )
  }

  @Test
  fun givenRoomsOnAnotherMap_whenOpened_thenOnlyTheWholeHomeCanBePicked() {
    open("05:40")
    waitFor(R.string.schedule_other_map)

    text(R.string.clean_type_rooms).assertIsNotEnabled()
    assertThat(
            compose
                .onAllNodesWithText(activity.getString(R.string.map_room_default, "1"))
                .fetchSemanticsNodes()
        )
        .isEmpty()
  }

  @Test
  fun givenARobotWithoutAMap_whenARoomScheduleIsOpened_thenSaysSoAndRoomsCannotBePicked() {
    hasMap = false
    reloadWith(ROOMS_HERE)
    open("06:10")

    waitFor(R.string.map_empty)
    text(R.string.clean_type_rooms).assertIsNotEnabled()
  }

  @Test
  fun givenTheRobotRefusesTheChange_whenSaved_thenTheDialogStaysOpen() {
    writesFail = true
    open("03:15")
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()
    sent()

    waitUntil {
      compose
          .onAllNodesWithText(activity.getString(R.string.schedule_save))
          .fetchSemanticsNodes()
          .any { SemanticsProperties.Disabled !in it.config }
    }
    text(R.string.schedule_edit).assertExists()
  }

  @Test
  fun givenASaveInFlight_whenCancelIsTapped_thenTheEditorStaysOpen() {
    writeGate = CountDownLatch(1)
    open("03:15")
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()
    waitUntil { session.state.value.schedulesSaving.isNotEmpty() }

    text(R.string.cancel).performClick()

    text(R.string.schedule_edit).assertExists()
    writeGate!!.countDown()
  }

  @Test
  fun givenASaveInFlight_whenTheEditorShows_thenNoneOfItsControlsCanBeChanged() {
    writeGate = CountDownLatch(1)
    reloadWith(ROOMS_HERE)
    open("06:10")
    val room = activity.getString(R.string.map_room_default, "1")
    waitFor(room)
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()
    waitUntil { session.state.value.schedulesSaving.isNotEmpty() }

    compose.onNodeWithText("Mon").assertIsNotEnabled()
    compose.onNodeWithText(room).assertIsNotEnabled()
    text(R.string.clean_type_auto).assertIsNotEnabled()
    text(R.string.clean_type_rooms).assertIsNotEnabled()
    compose
        .onNodeWithText(activity.getString(R.string.schedule_time), substring = true)
        .assertIsNotEnabled()
    text(R.string.schedule_save).assertIsNotEnabled()
    text(R.string.schedule_delete).assertIsNotEnabled()
    val switches = compose.onAllNodes(isToggleable()).fetchSemanticsNodes()
    assertThat(switches).hasSize(2)
    assertThat(switches).allMatch { SemanticsProperties.Disabled in it.config }
    writeGate!!.countDown()
  }

  @Test
  fun givenANewScheduleBeingAdded_whenCancelIsTapped_thenItsControlsAreDisabledAndTheEditorStays() {
    writeGate = CountDownLatch(1)
    text(R.string.schedule_add).performClick()
    text(R.string.schedule_save).performClick()
    waitUntil { session.state.value.schedulesSaving.isNotEmpty() }

    compose.onNodeWithText("Sun").assertIsNotEnabled()
    text(R.string.clean_type_auto).assertIsNotEnabled()
    text(R.string.schedule_save).assertIsNotEnabled()
    text(R.string.cancel).performClick()

    text(R.string.schedule_new).assertExists()
    writeGate!!.countDown()
  }

  @Test
  fun givenAStoredScheduleThatNamesNoMap_whenOpened_thenItsRoomsCannotBePicked() {
    reloadWith(NO_MAP)
    open("04:20")

    waitFor(R.string.schedule_other_map_whole)
    text(R.string.clean_type_rooms).assertIsNotEnabled()
  }

  @Test
  fun givenAWholeHomeScheduleOfAnotherMap_whenOpened_thenSaysRoomsCannotBePickedHere() {
    reloadWith(WHOLE_ELSEWHERE)
    open("07:30")

    waitFor(R.string.schedule_other_map_whole)
    text(R.string.clean_type_rooms).assertIsNotEnabled()
  }

  @Test
  fun givenAScheduleWithoutASid_whenShown_thenItCanBeNeitherSwitchedNorOpened() {
    reloadWith(NO_SID)

    compose.onAllNodes(isToggleable()).onFirst().assertIsNotEnabled()
    open("08:45")
    text(R.string.schedule_edit).assertDoesNotExist()
  }

  @Test
  fun givenASwitchBeingWritten_whenItsRowIsTapped_thenNoEditorOpens() {
    writeGate = CountDownLatch(1)
    compose.onAllNodes(isToggleable()).onFirst().performClick()
    waitUntil { session.state.value.schedulesSaving.isNotEmpty() }

    open("03:15")

    text(R.string.schedule_edit).assertDoesNotExist()
    writeGate!!.countDown()
  }

  @Test
  fun givenTheScheduleWasDeletedElsewhere_whenSaved_thenItLeavesTheList() {
    open("03:15")
    schedules = listOf(ELSEWHERE)
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()

    waitUntil { !shown("03:15 · ") }
    assertThat(writes()).isZero()
  }

  @Test
  fun givenTheSchedule_whenDeletedAndConfirmed_thenTheRobotGetsDel() {
    open("03:15")
    text(R.string.schedule_delete).performClick()
    compose.onAllNodesWithText(activity.getString(R.string.schedule_delete)).onLast().performClick()

    assertThat(sent()).isEqualTo(JsonParser.parseString("""{"act":"del","sid":"$SID"}"""))
  }

  private fun sent(): JsonObject {
    waitUntil { writes() > 0 }
    return robot.commands
        .single { it.get("cmdName").asString == "setSched_V2" }
        .getAsJsonObject("payload")
        .getAsJsonObject("body")
        .getAsJsonObject("data")
  }

  private companion object {
    const val GATE_SECONDS = 10L
    val FAILED = 200 to """{"ret":"fail","debug":"refused"}"""
    const val SID = "17000000000010"
    const val STORED =
        """{"enable":1,"trigger":"app","sid":"$SID","state":0,"repeat":"1111111","hour":3,
          "minute":15,"mid":"mid-1","mapNickName":"Map A","index":1,"content":{"name":"clean",
          "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}"""
    const val ELSEWHERE =
        """{"enable":1,"trigger":"app","sid":"17000000000011","state":0,"repeat":"0000011",
          "hour":5,"minute":40,"mid":"mid-other","mapNickName":"Map B","index":2,
          "content":{"name":"clean","jsonStr":
          "{\"router\":\"plan\",\"content\":{\"type\":\"spotArea\",\"value\":\"1\",\"subtype\":\"0\",\"areaName\":\"\"}}"}}"""
    const val ROOMS_HERE =
        """{"enable":1,"trigger":"app","sid":"17000000000012","state":0,"repeat":"1111111",
          "hour":6,"minute":10,"mid":"mid-1","mapNickName":"Map A","index":1,
          "content":{"name":"clean","jsonStr":
          "{\"router\":\"plan\",\"content\":{\"type\":\"spotArea\",\"value\":\"1\",\"subtype\":\"0\",\"areaName\":\"\"}}"}}"""
    const val WHOLE_ELSEWHERE =
        """{"enable":1,"trigger":"app","sid":"17000000000013","state":0,"repeat":"1111111",
          "hour":7,"minute":30,"mid":"mid-other","mapNickName":"Map B","index":2,
          "content":{"name":"clean",
          "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}"""
    const val NO_MAP =
        """{"enable":1,"trigger":"app","sid":"17000000000014","state":0,"repeat":"1111111",
          "hour":4,"minute":20,"mid":"","index":1,"content":{"name":"clean",
          "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}"""
    const val NO_SID =
        """{"enable":1,"trigger":"app","state":0,"repeat":"1111111","hour":8,"minute":45,
          "mid":"mid-1","mapNickName":"Map A","index":1,"content":{"name":"clean",
          "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}"""
  }
}
