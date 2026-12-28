package com.velo.bumperapp.ui

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.robolectric.Shadows.shadowOf

/** A phone paired with one hub that pairs with another while a robot of the first is on screen. */
class PairAgainTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robots are reached through the hub") }

  @Volatile private var held: IdlingDispatcher.Gate? = null

  private val polls = AtomicInteger()

  private val hub = FakeHub {
    if (it == "GET /api/v1/hub") held?.pass(60_000)
    if (it == "GET /api/v1/robots/${FakeHub.ECOVACS}/status") polls.incrementAndGet()
    if (it == "GET /api/v1/robots") Answer(200, FakeHub.robots("map")) else null
  }

  private val old = HubLink("https://hub.example.test", "old-token")

  private val paired = MemoryStore(hub = old, deviceId = FakeHub.ECOVACS)

  override fun store() = paired

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, lan = hub, io = work, compute = work)

  private fun pairAnew() {
    compose.runOnUiThread {
      session.pair(LanLogin("https://lan.example.test:30843", "owner", "secret"), "Phone")
    }
    assertShown(R.string.connection_robots)
    assertThat(paired.hub).isNotEqualTo(old)
  }

  private fun assertNoOldRobot() {
    assertShown(R.string.connection_robots)
    assertShown("Robot 1")
    settle()
    assertThat(
            compose
                .onAllNodes(hasText(activity.getString(R.string.home_clean_all)))
                .fetchSemanticsNodes()
        )
        .isEmpty()
    assertThat(session.state.value.device).isNull()
    val before = polls.get()
    compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)) }
    settle()
    assertThat(polls.get()).isEqualTo(before)
  }

  private fun pencil() =
      compose.onNodeWithContentDescription(activity.getString(R.string.connection_change))

  @Test
  fun givenARobotOnScreen_whenANewHubIsPairedAndCancelIsPressed_thenTheNewHubsRobotsShow() {
    pencil().performClick()
    pairAnew()

    text(R.string.cancel).performClick()

    assertNoOldRobot()
  }

  @Test
  fun givenARobotOnScreen_whenANewHubIsPairedAndBackIsPressed_thenTheNewHubsRobotsShow() {
    pencil().performClick()
    pairAnew()

    compose.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }

    assertNoOldRobot()
    assertThat(activity.isFinishing).isFalse()
  }

  @Test
  fun givenTheOldHubAnsweringUnderTheOpenForm_whenANewHubIsPairedAndCancelIsPressed_thenNoOldRobotComesBack() {
    held = work.Gate()
    val cold = newSession()
    newActivity()
    activity.setContent { App(cold) }
    compose.runOnUiThread { cold.start() }
    session = cold
    text(R.string.unreached_change).performClick()
    assertShown(R.string.pairing_url)
    held!!.open()
    assertShown(R.string.pairing_url)

    pairAnew()
    text(R.string.cancel).performClick()

    assertNoOldRobot()
  }
}
