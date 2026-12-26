package com.velo.bumperapp.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.BuildConfig
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The App section at the bottom of Settings, and the home card, through a paired hub. */
class AppSectionHubTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robot is reached through the hub") }

  override fun store() =
      MemoryStore(
          hub = HubLink("https://hub.example.test", "token-never-shown"),
          deviceId = FakeHub.ECOVACS,
      )

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = FakeHub(), io = work, compute = work)

  @Test
  fun givenAnEcovacsRobotWithAnError_whenHomeIsShown_thenTheErrorIsNamedFromItsOwnTable() {
    assertShown("Errors: The robot is hung up on something")
  }

  @Test
  fun givenAPairedHub_whenSettingsIsShown_thenTheVersionAndOnlyTheHubsHostAreShown() {
    text(R.string.tab_settings).performClick()

    assertShown(BuildConfig.VERSION_NAME)
    assertShown(R.string.settings_via_hub)
    assertShown("hub.example.test")
    listOf("token-never-shown", "https").forEach { hidden ->
      assertThat(compose.onAllNodes(hasText(hidden, substring = true)).fetchSemanticsNodes())
          .describedAs(hidden)
          .isEmpty()
    }
  }
}
