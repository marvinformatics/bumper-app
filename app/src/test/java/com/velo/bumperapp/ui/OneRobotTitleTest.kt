package com.velo.bumperapp.ui

import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** With one robot the title is its name only, with no robot menu. */
class OneRobotTitleTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robot is reached through the hub") }

  private val hub = FakeHub {
    if (it == "GET /api/v1/robots") Answer(200, FakeHub.example("api", "robots")) else null
  }

  override fun store() =
      MemoryStore(hub = HubLink("https://hub.example.test", "token"), deviceId = FakeHub.ECOVACS)

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, io = work, compute = work)

  @Test
  fun givenOneRobot_whenShown_thenTheTitleIsItsNameWithNoMenu() {
    assertShown("Robot 1")

    assertThat(compose.onAllNodes(hasText("Robot 1").and(hasClickAction())).fetchSemanticsNodes())
        .isEmpty()
    assertThat(
            compose
                .onAllNodes(
                    hasContentDescription(activity.getString(R.string.robot_switch, "Robot 1"))
                )
                .fetchSemanticsNodes()
        )
        .isEmpty()
  }
}
