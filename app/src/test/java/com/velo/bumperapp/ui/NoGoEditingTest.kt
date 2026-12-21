package com.velo.bumperapp.ui

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.google.gson.JsonObject
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Viewport
import java.io.IOException
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The no-go editor in the app's real Compose tree against a robot that keeps its zones. */
class NoGoEditingTest : AppTest() {
  private var mid = "mid-1"
  private val zones = linkedMapOf("4" to ZONE.value())
  private var nextId = 10
  private var addFailure: (() -> Pair<Int, String>)? = null
  private var deleteFails = false
  private var addsDropped = false
  private var onAdd = {}

  override val robot = FakeBumper { name, data ->
    val type = data.get("type")?.takeIf { it.isJsonPrimitive }?.asString
    when {
      name == "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      name == "getCachedMapInfo" -> FakeBumper.ok("""{"info":[{"mid":"$mid","using":1}]}""")
      name == "getMapSet" && type == "vw" ->
          FakeBumper.ok(
              """{"subsets":[${zones.keys.joinToString(",") { "{\"mssid\":\"$it\"}" }}]}"""
          )
      name == "getMapSubSet" && type == "vw" ->
          FakeBumper.ok("""{"value":"${zones.getValue(data.get("mssid").asString)}"}""")
      name == "setMapSubSet" -> write(data.get("act").asString, data)
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

  private fun write(act: String, data: JsonObject) =
      when {
        act == "add" && addFailure != null -> addFailure!!()
        act == "del" && deleteFails -> REFUSED
        act == "add" -> {
          onAdd()
          val id = "${nextId++}"
          if (!addsDropped) zones[id] = data.get("value").asString
          FakeBumper.ok("""{"mssid":"$id"}""")
        }
        else -> {
          zones.remove(data.get("mssid").asString)
          FakeBumper.ok("null")
        }
      }

  private fun writes() =
      robot.commands
          .filter { it.get("cmdName").asString == "setMapSubSet" }
          .map { it.getAsJsonObject("payload").getAsJsonObject("body").getAsJsonObject("data") }
          .map { it.get("act").asString + (it.get("mssid")?.asString ?: it.get("value").asString) }

  private fun shownZones() = session.state.value.map!!.map.zones.map { MmRect.of(it.polygon) }

  @Test
  fun givenAZoneDragged_whenSaved_thenTheMovedZoneIsAddedBeforeTheOldOneIsDeleted() {
    openEditor()
    val moved = MmRect(-17_500, -18_000, -16_500, -17_000)

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.done_zones_saved)

    assertThat(writes()).containsExactly("add${moved.value()}", "del4")
    assertThat(zones.values).containsExactly(moved.value())
    assertThat(shownZones()).containsExactly(moved)
  }

  @Test
  fun givenTheChosenZonesCornerDragged_whenSaved_thenTheResizedZoneReplacesIt() {
    openEditor()
    val resized = MmRect(-18_000, -18_000, -16_500, -16_500)

    tap(PointMm(-17_500, -17_500))
    drag(PointMm(-17_000, -17_000), PointMm(-16_500, -16_500))

    saveShowing(R.string.done_zones_saved)

    assertThat(writes()).containsExactly("add${resized.value()}", "del4")
    assertThat(shownZones()).containsExactly(resized)
  }

  @Test
  fun givenAZoneAdded_whenSaved_thenAMetreSquareAtTheCentreOfTheViewIsAdded() {
    openEditor()

    text(R.string.map_add_no_go).performClick()

    saveShowing(R.string.done_zones_saved)

    val centre = viewport().toMm(session.state.value.map!!.frame, size().x / 2, size().y / 2)
    val added =
        MmRect.of(
            Regex("-?\\d+")
                .findAll(zones.getValue("10"))
                .map { it.value.toInt() }
                .chunked(2) { (x, y) -> PointMm(x, y) }
                .toList()
        )!!
    assertThat(writes()).containsExactly("add${added.value()}")
    assertThat(added.right - added.left).isEqualTo(1_000)
    assertThat(added.top - added.bottom).isEqualTo(1_000)
    assertThat(added.left % 50).isZero()
    assertThat(added.contains(centre)).isTrue()
    assertThat(shownZones()).containsExactly(ZONE, added)
  }

  @Test
  fun givenAZoneDeletedAndConfirmed_whenSaved_thenTheRobotDeletesIt() {
    openEditor()

    tap(PointMm(-17_500, -17_500))
    text(R.string.map_delete_zone).performClick()
    text(R.string.delete).performClick()
    settle()
    assertThat(writes()).isEmpty()

    saveShowing(R.string.done_zones_saved)

    assertThat(writes()).containsExactly("del4")
    assertThat(shownZones()).isEmpty()
  }

  @Test
  fun givenTheRobotRefusesTheNewZone_whenSaved_thenTheOldZoneIsKeptAndShownWithTheError() {
    openEditor()
    addFailure = { REFUSED }

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(activity.getString(R.string.error_robot, "setMapSubSet", "refused"))

    assertThat(writes().map { it.take(3) }).containsExactly("add")
    assertThat(zones.values).containsExactly(ZONE.value())
    assertThat(shownZones()).containsExactly(ZONE)
    text(R.string.save).assertIsNotEnabled()
  }

  @Test
  fun givenTheRobotAcceptsTheNewZoneButDoesNotKeepIt_whenSaved_thenTheOldZoneIsNotDeleted() {
    openEditor()
    addsDropped = true

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.error_zone_not_stored)

    assertThat(writes().map { it.take(3) }).containsExactly("add")
    assertThat(shownZones()).containsExactly(ZONE)
  }

  @Test
  fun givenTheOldZoneCannotBeDeleted_whenSaved_thenBothZonesOnTheRobotAreShownWithTheError() {
    openEditor()
    deleteFails = true
    val moved = MmRect(-17_500, -18_000, -16_500, -17_000)

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(activity.getString(R.string.error_robot, "setMapSubSet", "refused"))

    assertThat(writes()).containsExactly("add${moved.value()}", "del4")
    assertThat(shownZones()).containsExactly(ZONE, moved)
  }

  @Test
  fun givenTheRobotSwitchedMaps_whenSaved_thenNothingIsWrittenAndTheNewMapLoads() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))
    mid = "mid-2"

    saveShowing(R.string.error_map_changed)

    assertThat(writes()).isEmpty()
    assertThat(session.state.value.map!!.map.mid).isEqualTo("mid-2")
    assertThat(shownZones()).containsExactly(ZONE)
  }

  @Test
  fun givenAZoneThatIsNotARectangle_whenDragged_thenItStaysAndThereIsNothingToSave() {
    zones["4"] = "[-18000,-17500,-17500,-17000,-17000,-17500,-17500,-18000]"
    openEditor()

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    text(R.string.save).assertIsNotEnabled()
  }

  @Test
  fun givenUnsavedEdits_whenBack_thenTheyAreDroppedAndBackAgainLeavesTheEditor() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))
    text(R.string.save).assertIsEnabled()

    back()

    text(R.string.save).assertIsNotEnabled()
    text(R.string.map_hint_no_go).assertExists()

    back()

    text(R.string.map_hint_rooms).assertExists()
    assertThat(writes()).isEmpty()
  }

  @Test
  fun givenTheZoneWasReshapedOnTheRobotUnderTheSameId_whenSaved_thenNothingIsWritten() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))
    val elsewhere = MmRect(-19_000, -19_000, -18_500, -18_500)
    zones["4"] = elsewhere.value()

    saveShowing(R.string.error_zones_changed)

    assertThat(writes()).isEmpty()
    assertThat(shownZones()).containsExactly(elsewhere)
  }

  @Test
  fun givenTheOldZoneIsReshapedWhileTheNewOneIsAdded_whenSaved_thenTheOldOneIsNotDeleted() {
    openEditor()
    val moved = MmRect(-17_500, -18_000, -16_500, -17_000)
    val elsewhere = MmRect(-19_000, -19_000, -18_500, -18_500)
    onAdd = { zones["4"] = elsewhere.value() }

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.error_zones_changed)

    assertThat(writes()).containsExactly("add${moved.value()}")
    assertThat(shownZones()).containsExactly(elsewhere, moved)
  }

  @Test
  fun givenTheRobotTimesOutOnTheNewZone_whenSaved_thenItSaysTheZonesMayHaveBeenSaved() {
    openEditor()
    addFailure = { 200 to """{"ret":"fail","debug":"wait for response timed out"}""" }

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.error_zones_unknown)

    assertThat(writes().map { it.take(3) }).containsExactly("add")
  }

  @Test
  fun givenTheServerCannotBeReachedForTheNewZone_whenSaved_thenItSaysTheZonesMayHaveBeenSaved() {
    openEditor()
    addFailure = { throw IOException("connection reset") }

    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.error_zones_unknown)

    assertThat(writes().map { it.take(3) }).containsExactly("add")
  }

  @Test
  fun givenTheTargetRectangleIsAlreadyAnotherZone_whenTheNewZoneIsNotKept_thenTheOldIsNotDeleted() {
    val moved = MmRect(-17_500, -18_000, -16_500, -17_000)
    zones["5"] = moved.value()
    addsDropped = true
    openEditor()

    drag(PointMm(-17_800, -17_500), PointMm(-17_300, -17_500))

    saveShowing(R.string.error_zone_not_stored)

    assertThat(writes()).containsExactly("add${moved.value()}")
    assertThat(shownZones()).containsExactly(ZONE, moved)
  }

  @Test
  fun givenAScreenReader_whenTheZoneActionsAreUsed_thenTheChosenZoneMovesAndIsSaved() {
    openEditor()
    val map = compose.onNodeWithTag(MAP_TAG)
    map.assertContentDescriptionEquals(
        activity.resources.getQuantityString(R.plurals.map_zones_count, 1, 1)
    )

    act(R.string.map_zone_next)
    map.assertContentDescriptionContains(
        activity.getString(R.string.map_zone_chosen, 1, 1),
        substring = true,
    )
    act(R.string.map_zone_right)
    act(R.string.map_zone_right)
    act(R.string.map_zone_up)
    act(R.string.map_zone_grow)

    saveShowing(R.string.done_zones_saved)

    assertThat(shownZones()).containsExactly(MmRect(-17_950, -18_000, -16_850, -16_900))
  }

  @Test
  fun givenAScreenReader_whenTheDeleteActionIsUsedAndConfirmed_thenTheZoneIsDeleted() {
    openEditor()

    act(R.string.map_zone_next)
    act(R.string.map_delete_zone)
    text(R.string.delete).performClick()

    saveShowing(R.string.done_zones_saved)

    assertThat(writes()).containsExactly("del4")
  }

  @Test
  fun givenUnsavedEdits_whenAnotherTabIsOpenedAndTheNoGoChipTappedAgain_thenTheEditsStay() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    text(R.string.tab_home).performClick()
    settle()
    openEditor()
    text(R.string.map_mode_no_go).performClick()
    settle()

    text(R.string.save).assertIsEnabled()
    saveShowing(R.string.done_zones_saved)
    assertThat(shownZones()).containsExactly(MmRect(-17_500, -18_000, -16_500, -17_000))
  }

  @Test
  fun givenUnsavedEdits_whenAnotherModeIsChosen_thenTheEditsAreDropped() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    text(R.string.map_mode_rooms).performClick()
    settle()
    text(R.string.map_mode_no_go).performClick()
    settle()

    text(R.string.save).assertIsNotEnabled()
    assertThat(session.state.value.zoneDraft).isNull()
  }

  @Test
  fun givenUnsavedEdits_whenTheMapIsReloadedWithChangedZones_thenTheEditsAreDropped() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))
    zones["4"] = MmRect(-16_000, -16_000, -15_000, -15_000).value()

    text(R.string.map_reload).performClick()
    settle()

    text(R.string.save).assertIsNotEnabled()
    assertThat(shownZones()).containsExactly(MmRect(-16_000, -16_000, -15_000, -15_000))
  }

  @Test
  fun givenUnsavedEdits_whenTheMapIsReloadedWithTheSameZones_thenTheEditsStay() {
    openEditor()
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    text(R.string.map_reload).performClick()
    settle()

    saveShowing(R.string.done_zones_saved)
    assertThat(shownZones()).containsExactly(MmRect(-17_500, -18_000, -16_500, -17_000))
  }

  @Test
  fun givenTheServerFailsOnTheNewZone_whenSaved_thenItSaysTheZonesMayHaveBeenSaved() {
    openEditor()
    addFailure = { 502 to "bad gateway" }
    drag(PointMm(-17_500, -17_500), PointMm(-17_000, -17_500))

    saveShowing(R.string.error_zones_unknown)

    assertThat(writes().map { it.take(3) }).containsExactly("add")
  }

  @Test
  fun givenAScreenReader_whenTheZoneIsMovedLeftDownAndShrunk_thenThatIsSaved() {
    openEditor()

    act(R.string.map_zone_next)
    act(R.string.map_zone_left)
    act(R.string.map_zone_down)
    act(R.string.map_zone_shrink)

    saveShowing(R.string.done_zones_saved)

    assertThat(shownZones()).containsExactly(MmRect(-18_000, -18_000, -17_100, -17_100))
  }

  private fun act(@StringRes label: Int) {
    val name = activity.getString(label)
    val actions =
        compose.onNodeWithTag(MAP_TAG).fetchSemanticsNode().config[SemanticsActions.CustomActions]
    val action =
        actions.find { it.label == name } ?: error("no \"$name\" in ${actions.map { it.label }}")
    compose.runOnUiThread { action.action() }
    settle()
  }

  private fun saveShowing(message: String) {
    compose.mainClock.autoAdvance = false
    try {
      text(R.string.save).performClick()
      repeat(50) {
        settle()
        compose.mainClock.advanceTimeBy(100)
        if (compose.onAllNodes(hasText(message)).fetchSemanticsNodes().isNotEmpty()) return
      }
      error("\"$message\" never shown")
    } finally {
      compose.mainClock.autoAdvance = true
      settle()
    }
  }

  private fun saveShowing(@StringRes message: Int) = saveShowing(activity.getString(message))

  private fun openEditor() {
    text(R.string.tab_map).performClick()
    settle()
    text(R.string.map_mode_no_go).performClick()
    settle()
    val s = session.state.value
    assertThat(s.map).withFailMessage { "no map: ${s.mapError} empty=${s.mapEmpty}" }.isNotNull()
  }

  private fun size() =
      compose.onNodeWithTag(MAP_TAG).fetchSemanticsNode().size.let {
        Offset(it.width.toFloat(), it.height.toFloat())
      }

  private fun viewport() = Viewport.fit(session.state.value.map!!.frame, size().x, size().y)

  private fun screen(p: PointMm) =
      viewport().toScreen(session.state.value.map!!.frame, p).let { Offset(it.x, it.y) }

  private fun tap(at: PointMm) {
    val point = screen(at)
    compose.onNodeWithTag(MAP_TAG).performTouchInput { click(point) }
    settle()
  }

  private fun drag(from: PointMm, to: PointMm) {
    val start = screen(from)
    val end = screen(to)
    compose.onNodeWithTag(MAP_TAG).performTouchInput { swipe(start, end, 300) }
    settle()
  }

  private fun back() {
    compose.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    settle()
  }

  private companion object {
    val ZONE = MmRect(-18_000, -18_000, -17_000, -17_000)
    val REFUSED = 200 to """{"ret":"fail","debug":"refused"}"""

    fun MmRect.value() = "[" + corners.joinToString(",") { "${it.x},${it.y}" } + "]"
  }
}
