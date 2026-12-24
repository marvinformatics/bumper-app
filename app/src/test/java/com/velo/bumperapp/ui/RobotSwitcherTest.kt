package com.velo.bumperapp.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Test
import org.robolectric.Robolectric

/** The robot menu on the top bar's title, through a fake hub with the T9 and the ROIDMI. */
class RobotSwitcherTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robots are reached through the hub") }

  private var roidmiMap = true

  @Volatile private var roidmiOnline = true

  @Volatile private var writeGate: IdlingDispatcher.Gate? = null

  @Volatile private var zonesReadGate: IdlingDispatcher.Gate? = null

  @Volatile private var mapChangedOnSave = false

  private val hub = FakeHub {
    if (it == "PUT /api/v1/robots/did-1/zones" || it == "PUT /api/v1/robots/did-1/schedules") {
      writeGate?.pass(60_000)
    }
    val zonesRead = zonesReadGate
    if (mapChangedOnSave && it == "PUT /api/v1/robots/did-1/zones") {
      FakeHub.error(409, "changed", "map_changed")
    } else if (it == "GET /api/v1/robots/did-1/zones" && zonesRead != null) {
      zonesRead.pass(60_000)
      FakeHub.error(503, "busy")
    } else if (it == "GET /api/v1/robots/did-2/schedules") {
      Answer(
          200,
          FakeHub.example("api", "schedules").replace("\"enabled\": false", "\"enabled\": true"),
      )
    } else if (it == "GET /api/v1/robots") {
      val robots = if (roidmiMap) FakeHub.robots("map", "rooms", "area", "spot") else FakeHub.ROBOTS
      Answer(
          200,
          robots.replace("\"model-2\",\"online\":true", "\"model-2\",\"online\":$roidmiOnline"),
      )
    } else {
      null
    }
  }

  private lateinit var store: MemoryStore

  override fun store() =
      MemoryStore(hub = HubLink("https://hub.example.test", "token"), deviceId = FakeHub.ECOVACS)
          .also { store = it }

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, io = work, compute = work)

  private fun switchTo(from: String, to: String) {
    compose
        .onNodeWithContentDescription(activity.getString(R.string.robot_switch, from))
        .performClick()
    settle()
    compose.onNodeWithText(to, substring = true).performClick()
    settle()
  }

  private fun tab(id: Int) = compose.onNodeWithText(activity.getString(id))

  private fun showSaving(session: Session, registry: SaveableStateRegistry) {
    activity.setContent {}
    activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    activity.setContent {
      CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { App(session) }
    }
  }

  private fun assertTitle(name: String) {
    settle()
    assertThat(
            compose
                .onAllNodes(hasContentDescription(activity.getString(R.string.robot_switch, name)))
                .fetchSemanticsNodes()
        )
        .hasSize(1)
  }

  @After
  fun openTheGate() {
    writeGate?.open()
    zonesReadGate?.open()
  }

  @Test
  fun givenASaveRefusedForAChangedMapAfterASwitch_whenItEnds_thenTheNewRobotsMapIsNotReloaded() {
    tab(R.string.tab_map).performClick()
    assertShown(R.string.map_hint_rooms)
    mapChangedOnSave = true
    writeGate = work.Gate()
    compose.runOnUiThread {
      session.saveZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), "mid-1:x"))
    }
    settle()

    val t9 = session.state.value.device!!
    compose.runOnUiThread { session.select(t9.copy(did = "did-2", nick = "Robot 3")) }
    assertShown(R.string.map_hint_rooms)
    hub.requests.clear()
    writeGate!!.open()
    settle()

    assertThat(hub.calls).doesNotContain("GET /api/v1/robots/did-2/map")
    assertThat(session.state.value.message).isNull()
  }

  @Test
  fun givenZonesReadBackFailingAfterASwitch_whenItEnds_thenTheNewRobotsMapStays() {
    tab(R.string.tab_map).performClick()
    assertShown(R.string.map_hint_rooms)
    zonesReadGate = work.Gate()
    compose.runOnUiThread {
      session.saveZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), "mid-1:x"))
    }
    settle()

    val t9 = session.state.value.device!!
    compose.runOnUiThread { session.select(t9.copy(did = "did-2", nick = "Robot 3")) }
    assertShown(R.string.map_hint_rooms)
    assertThat(session.state.value.map).isNotNull()
    zonesReadGate!!.open()
    settle()

    assertThat(session.state.value.map).isNotNull()
    assertThat(session.state.value.mapError).isNull()
  }

  @Test
  fun givenNoGoZonesBeingSaved_whenTheTitleShows_thenItCannotBeTapped() {
    assertDisabledWhile {
      session.saveZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), "mid-1:x"))
    }
  }

  @Test
  fun givenAScheduleBeingSaved_whenTheTitleShows_thenItCannotBeTapped() {
    assertDisabledWhile {
      session.switchSchedule(session.state.value.overview!!.schedules.first(), false)
    }
  }

  @Test
  fun givenASwitchOffStillWriting_whenAnotherRobotWithTheSameScheduleIsShown_thenItStaysOn() {
    assertOwnSchedulesAfterSwitching { it.enabled }
  }

  @Test
  fun givenASwitchOnStillWriting_whenAnotherRobotWithTheSameScheduleIsShown_thenItStaysOn() {
    assertOwnSchedulesAfterSwitching { !it.enabled }
  }

  private fun assertOwnSchedulesAfterSwitching(which: (Schedule) -> Boolean) {
    val schedule = session.state.value.overview!!.schedules.first(which)
    writeGate = work.Gate()
    compose.runOnUiThread { session.switchSchedule(schedule, !schedule.enabled) }
    settle()

    val t9 = session.state.value.device!!
    compose.runOnUiThread { session.select(t9.copy(did = "did-2", nick = "Robot 3")) }
    settle()

    assertThat(session.state.value.overview!!.schedules.map { it.enabled }).containsOnly(true)
    writeGate!!.open()
    settle()
    assertThat(session.state.value.overview!!.schedules.map { it.enabled }).containsOnly(true)
    assertThat(session.state.value.schedulesSaving).isEmpty()
  }

  @Test
  fun givenZonesStillSaving_whenAnotherRobotIsShownAndItsZonesEdited_thenTheEditsStay() {
    writeGate = work.Gate()
    compose.runOnUiThread {
      session.saveZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), "mid-1:x"))
    }
    settle()

    val t9 = session.state.value.device!!
    val draft = ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 2, 2), "mid-1:y")
    compose.runOnUiThread {
      session.select(t9.copy(did = "did-2", nick = "Robot 3"))
      session.editZones(draft)
    }
    writeGate!!.open()
    settle()

    assertThat(session.state.value.zoneDraft).isEqualTo(draft)
    assertThat(session.state.value.zonesSaving).isFalse()
  }

  private fun assertDisabledWhile(write: () -> Unit) {
    writeGate = work.Gate()
    compose.runOnUiThread(write)
    settle()

    compose
        .onNodeWithContentDescription(activity.getString(R.string.robot_switch, "Robot 1"))
        .assertIsNotEnabled()

    writeGate!!.open()
    settle()
    compose
        .onNodeWithContentDescription(activity.getString(R.string.robot_switch, "Robot 1"))
        .assertIsEnabled()
  }

  @Test
  fun givenTwoRobots_whenTheMenuIsOpened_thenEachShowsOnlineOrOfflineAndTheShownOneIsChecked() {
    roidmiOnline = false
    compose
        .onNodeWithContentDescription(activity.getString(R.string.robot_switch, "Robot 1"))
        .performClick()
    settle()

    compose.onNodeWithText("Robot 1, online").assertIsSelected()
    compose.onNodeWithText("Robot 2, offline").assertIsNotSelected()
    assertThat(hub.calls.filter { it == "GET /api/v1/robots" }).hasSize(2)
  }

  @Test
  fun givenHome_whenSwitchedBothWays_thenEachRobotsHomeIsShownAndTheChoiceIsKept() {
    switchTo("Robot 1", "Robot 2")

    assertTitle("Robot 2")
    assertShown(R.string.home_mode)
    tab(R.string.tab_home).assertIsSelected()
    assertThat(store.deviceId).isEqualTo(FakeHub.ROIDMI)

    switchTo("Robot 2", "Robot 1")

    assertTitle("Robot 1")
    tab(R.string.tab_home).assertIsSelected()
    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.home_mode)))
                .fetchSemanticsNodes()
        )
        .isEmpty()
    assertThat(store.deviceId).isEqualTo(FakeHub.ECOVACS)
    assertThat(hub.calls).allMatch { it.startsWith("GET ") }
  }

  @Test
  fun givenTheMap_whenSwitchedBothWaysBetweenRobotsWithMaps_thenTheMapTabStaysAndEachMapIsRead() {
    tab(R.string.tab_map).performClick()
    settle()

    switchTo("Robot 1", "Robot 2")

    assertTitle("Robot 2")
    tab(R.string.tab_map).assertIsSelected()
    assertThat(hub.calls).contains("GET /api/v1/robots/r-1/map")
    hub.requests.clear()

    switchTo("Robot 2", "Robot 1")

    assertTitle("Robot 1")
    tab(R.string.tab_map).assertIsSelected()
    assertThat(hub.calls).contains("GET /api/v1/robots/did-1/map")
    assertThat(hub.calls).allMatch { it.startsWith("GET ") }
  }

  @Test
  fun givenARoomPicked_whenSwitchedToARobotWithTheSameMapId_thenNoRoomIsPicked() {
    tab(R.string.tab_map).performClick()
    assertShown(R.string.map_hint_rooms)
    val top = text(R.string.map_hint_rooms).fetchSemanticsNode().boundsInRoot.bottom
    val bottom =
        compose
            .onNodeWithText(activity.getString(R.string.map_clean_selected, 0))
            .fetchSemanticsNode()
            .boundsInRoot
            .top
    compose.onRoot().performTouchInput { click(Offset(centerX, (top + bottom) / 2)) }
    compose.onNodeWithText(activity.getString(R.string.map_clean_selected, 1)).assertIsEnabled()

    switchTo("Robot 1", "Robot 2")

    assertShown(R.string.map_hint_rooms)
    compose.onNodeWithText(activity.getString(R.string.map_clean_selected, 0)).assertIsNotEnabled()
  }

  @Test
  fun givenTheZoneMode_whenSwitched_thenTheNewRobotsMapOpensInRoomsMode() {
    tab(R.string.tab_map).performClick()
    assertShown(R.string.map_hint_rooms)
    text(R.string.map_mode_zone).performClick()
    assertShown(R.string.map_hint_zone)

    switchTo("Robot 1", "Robot 2")

    assertShown(R.string.map_hint_rooms)
    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.map_hint_zone)))
                .fetchSemanticsNodes()
        )
        .isEmpty()
  }

  @Test
  fun givenTheMap_whenSwitchedToARobotWithoutOne_thenHomeIsShownAndStaysOnTheWayBack() {
    roidmiMap = false
    tab(R.string.tab_map).performClick()
    settle()

    switchTo("Robot 1", "Robot 2")

    assertShown(R.string.home_mode)
    tab(R.string.tab_home).assertIsSelected()
    assertThat(
            compose.onAllNodes(hasText(activity.getString(R.string.tab_map))).fetchSemanticsNodes()
        )
        .isEmpty()

    switchTo("Robot 2", "Robot 1")

    assertTitle("Robot 1")
    tab(R.string.tab_home).assertIsSelected()
  }

  @Test
  fun givenTheMap_whenARobotWithoutOneIsPickedOnTheConnectionScreen_thenHomeStaysOnTheWayBack() {
    roidmiMap = false
    compose.runOnUiThread { session.refreshRobots() }
    tab(R.string.tab_map).performClick()
    settle()

    compose
        .onNodeWithContentDescription(activity.getString(R.string.connection_change))
        .performClick()
    settle()
    compose.onNodeWithText("Robot 2").performScrollTo().performClick()
    assertTitle("Robot 2")

    switchTo("Robot 2", "Robot 1")

    assertTitle("Robot 1")
    tab(R.string.tab_home).assertIsSelected()
  }

  @Test
  fun givenTheMap_whenTheAppIsRestoredBeforeTheRobotIsListed_thenTheMapComesBack() {
    val saving = SaveableStateRegistry(null) { true }
    showSaving(session, saving)
    tab(R.string.tab_map).performClick()
    assertShown(R.string.map_hint_rooms)

    val restored = newSession()
    showSaving(
        restored,
        SaveableStateRegistry(compose.runOnUiThread { saving.performSave() }) { true },
    )
    settle()
    compose.runOnUiThread { restored.start() }

    assertShown(R.string.map_hint_rooms)
    tab(R.string.tab_map).assertIsSelected()
  }

  @Test
  fun givenSettings_whenSwitchedBothWays_thenSettingsStaysWithEachRobotsOwn() {
    tab(R.string.tab_settings).performClick()
    assertShown(R.string.settings_consumables)

    switchTo("Robot 1", "Robot 2")

    assertShown(R.string.settings_double_clean)
    tab(R.string.tab_settings).assertIsSelected()
    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.settings_consumables)))
                .fetchSemanticsNodes()
        )
        .isEmpty()

    switchTo("Robot 2", "Robot 1")

    assertShown(R.string.settings_consumables)
    tab(R.string.tab_settings).assertIsSelected()
    assertThat(hub.calls).allMatch { it.startsWith("GET ") }
  }
}
