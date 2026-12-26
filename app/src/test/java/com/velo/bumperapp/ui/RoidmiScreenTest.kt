package com.velo.bumperapp.ui

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The ROIDMI through the fake hub: status, the controls and its own settings, nothing more. */
class RoidmiScreenTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the ROIDMI is reached through the hub") }

  private val hub = FakeHub()

  override fun store() =
      MemoryStore(hub = HubLink("https://hub.example.test", "token"), deviceId = FakeHub.ROIDMI)

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, io = work, compute = work)

  @Test
  fun givenTheRoidmi_whenHomeIsShown_thenItsFanModeAndWaterAreOfferedWithOff() {
    assertShown(R.string.home_mode)

    text(R.string.mode_sweep).assertIsSelected()
    text(R.string.suction_standard).assertIsSelected()
    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.suction_off)))
                .fetchSemanticsNodes()
        )
        .hasSize(2)
    assertShown(R.string.home_clean_all)
    assertShown(R.string.home_locate)
  }

  @Test
  fun givenTheRoidmiWithAFault_whenHomeIsShown_thenTheFaultIsNamed() {
    assertShown("Errors: Can't reach the area")
  }

  @Test
  fun givenTheRoidmi_whenItsModeIsChosen_thenTheHubIsPatched() {
    assertShown(R.string.home_mode)

    text(R.string.mode_sweep_and_mop).performClick()
    settle()

    assertThat(hub.bodies("PATCH /api/v1/robots/r-1/settings").single().toString())
        .isEqualTo("""{"mode":"sweep_and_mop"}""")
  }

  @Test
  fun givenTheRoidmiSettings_whenDoubleCleanIsSwitchedOn_thenTheHubIsPatched() {
    compose.onNodeWithText(activity.getString(R.string.tab_settings)).performClick()
    assertShown(R.string.settings_double_clean)

    val switches = compose.onAllNodes(isToggleable())
    assertThat(switches.fetchSemanticsNodes()).hasSize(1)
    switches.onFirst().assertIsOff().performClick()
    settle()

    assertThat(hub.bodies("PATCH /api/v1/robots/r-1/settings").single().toString())
        .isEqualTo("""{"double_clean":true}""")
  }

  @Test
  fun givenNoCapabilities_whenShown_thenThereIsNoMapTabAndSettingsHasNoSchedules() {
    assertThat(
            compose.onAllNodes(hasText(activity.getString(R.string.tab_map))).fetchSemanticsNodes()
        )
        .isEmpty()

    compose.onNodeWithText(activity.getString(R.string.tab_settings)).performClick()
    assertShown(R.string.phones_title)

    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.settings_schedules)))
                .fetchSemanticsNodes()
        )
        .isEmpty()
    assertThat(hub.calls).noneMatch { it.endsWith("/schedules") || it.endsWith("/map") }
  }
}
