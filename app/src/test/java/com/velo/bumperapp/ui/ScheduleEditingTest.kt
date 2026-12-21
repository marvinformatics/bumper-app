package com.velo.bumperapp.ui

import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onAllNodesWithText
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

/** The schedule list and editor on the Settings tab, against a robot with one schedule. */
class ScheduleEditingTest : AppTest() {
  override val robot = FakeBumper { name, data ->
    when (name) {
      "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      "getSched_V2" -> FakeBumper.ok("[$STORED]")
      "setSched_V2" -> FakeBumper.ok("{}")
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

  @Test
  fun givenTheSchedulesSwitch_whenTurnedOff_thenTheRobotGetsTheScheduleWithEnableOff() {
    compose.onNode(isToggleable()).performClick()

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
  fun givenTheSchedule_whenSwitchedToARoom_thenThePlanNamesIt() {
    compose.onNodeWithText("03:15", substring = true).performClick()
    text(R.string.clean_type_rooms).performClick()
    val room = activity.getString(R.string.map_room_default, "1")
    waitFor(room)
    compose.onNodeWithText(room).performClick()
    text(R.string.schedule_save).performClick()

    val plan = JsonParser.parseString(sent().getAsJsonObject("content").get("jsonStr").asString)
    assertThat(plan)
        .isEqualTo(
            JsonParser.parseString(
                """{"router":"plan","content":{"type":"spotArea","value":"1"}}"""
            )
        )
  }

  @Test
  fun givenTheSchedule_whenDeletedAndConfirmed_thenTheRobotGetsDel() {
    compose.onNodeWithText("03:15", substring = true).performClick()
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
  }
}
