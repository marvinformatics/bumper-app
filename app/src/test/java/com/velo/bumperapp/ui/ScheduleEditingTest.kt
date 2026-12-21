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
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test

/**
 * The schedule list and editor on the Settings tab, against a robot with a whole-home schedule on
 * the shown map and a room schedule on another map.
 */
class ScheduleEditingTest : AppTest() {
  private var schedules = listOf(STORED, ELSEWHERE)
  private var writesFail = false
  private var hasMap = true

  override val robot = FakeBumper { name, data ->
    when {
      name == "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      name == "getSched_V2" -> FakeBumper.ok(schedules.joinToString(",", "[", "]"))
      name == "setSched_V2" && writesFail -> 200 to """{"ret":"fail","debug":"refused"}"""
      name == "setSched_V2" -> FakeBumper.ok("{}")
      name == "getCachedMapInfo" && !hasMap -> FakeBumper.ok("""{"info":[]}""")
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

  @Before
  fun openSettings() {
    text(R.string.tab_settings).performClick()
    waitFor("03:15 · ${activity.getString(R.string.clean_type_auto)}")
  }

  private fun open(time: String) = compose.onNodeWithText(time, substring = true).performClick()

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
    schedules = listOf(ROOMS_HERE)
    text(R.string.tab_home).performClick()
    text(R.string.tab_settings).performClick()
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
  fun givenTheScheduleWasDeletedElsewhere_whenSaved_thenItLeavesTheList() {
    open("03:15")
    schedules = listOf(ELSEWHERE)
    compose.onNodeWithText("Sun").performClick()
    text(R.string.schedule_save).performClick()

    waitUntil { !shown("03:15 · ") }
    assertThat(robot.commands.map { it.get("cmdName").asString }).doesNotContain("setSched_V2")
  }

  private fun shown(part: String) =
      compose.onAllNodesWithText(part, substring = true).fetchSemanticsNodes().isNotEmpty()

  @Test
  fun givenTheSchedule_whenDeletedAndConfirmed_thenTheRobotGetsDel() {
    open("03:15")
    text(R.string.schedule_delete).performClick()
    compose.onAllNodesWithText(activity.getString(R.string.schedule_delete)).onLast().performClick()

    assertThat(sent()).isEqualTo(JsonParser.parseString("""{"act":"del","sid":"$SID"}"""))
  }

  private fun sent(): JsonObject {
    waitUntil { robot.commands.any { it.get("cmdName").asString == "setSched_V2" } }
    return robot.commands
        .single { it.get("cmdName").asString == "setSched_V2" }
        .getAsJsonObject("payload")
        .getAsJsonObject("body")
        .getAsJsonObject("data")
  }

  private companion object {
    const val SID = "17000000000010"
    const val STORED =
        """{"enable":1,"trigger":"app","sid":"$SID","state":0,"repeat":"1111111","hour":3,
          "minute":15,"mid":"mid-1","mapNickName":"Map1","index":1,"content":{"name":"clean",
          "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}"""
    const val ELSEWHERE =
        """{"enable":1,"trigger":"app","sid":"17000000000011","state":0,"repeat":"0000011",
          "hour":5,"minute":40,"mid":"mid-other","mapNickName":"Map2","index":2,
          "content":{"name":"clean","jsonStr":
          "{\"router\":\"plan\",\"content\":{\"type\":\"spotArea\",\"value\":\"1\",\"subtype\":\"0\",\"areaName\":\"\"}}"}}"""
    const val ROOMS_HERE =
        """{"enable":1,"trigger":"app","sid":"17000000000012","state":0,"repeat":"1111111",
          "hour":6,"minute":10,"mid":"mid-1","mapNickName":"Map1","index":1,
          "content":{"name":"clean","jsonStr":
          "{\"router\":\"plan\",\"content\":{\"type\":\"spotArea\",\"value\":\"1\",\"subtype\":\"0\",\"areaName\":\"\"}}"}}"""
  }
}
