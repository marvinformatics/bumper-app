package com.velo.bumperapp.ui

import androidx.activity.compose.setContent
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** A phone with a direct Bumper login whose server doesn't answer when the app starts. */
class UnreachedBumperTest : AppTest() {
  override val robot = FakeBumper { name, data ->
    FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
        ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
  }

  @Volatile private var failure: Reason? = null

  @Volatile private var held: IdlingDispatcher.Gate? = null

  private val server = Server("http://bumper.test")

  private val saved = MemoryStore(server, FakeBumper.DEVICE.did)

  override fun store() = saved

  override fun remote(store: MemoryStore): Remote =
      BumperRemote(
          {
            held?.pass(60_000)
            failure?.let { throw BumperException(it) } ?: listOf(FakeBumper.DEVICE)
          },
          store,
      ) { server, device ->
        Robot(robot.client(server), device, io = work, compute = work)
      }

  private fun coldStart() {
    val cold = newSession()
    newActivity()
    activity.setContent { App(cold) }
    compose.runOnUiThread { cold.start() }
    session = cold
    settle()
  }

  private fun assertGone(id: Int) {
    settle()
    assertThat(compose.onAllNodes(hasText(activity.getString(id))).fetchSemanticsNodes()).isEmpty()
  }

  @Test
  fun givenABumperLoginAwayFromHome_whenTheAppStarts_thenItNamesTheRobotAndOffersARetry() {
    failure = Reason.Unreachable("timeout")

    coldStart()

    assertShown("Some Robot")
    assertShown(R.string.unreached_server)
    assertShown(R.string.unreached_server_detail)
    assertGone(R.string.connection_url)
    assertThat(saved.server).isEqualTo(server)
    assertThat(saved.deviceId).isEqualTo(FakeBumper.DEVICE.did)
  }

  @Test
  fun givenTheServerOutOfReachAtStart_whenRetryIsTappedBackHome_thenTheRobotShows() {
    failure = Reason.Unreachable("timeout")
    coldStart()
    failure = null

    text(R.string.retry).performClick()

    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenTheServerOutOfReachAtStart_whenChangeConnectionIsTapped_thenTheBumperFormShows() {
    failure = Reason.Unreachable("timeout")
    coldStart()

    text(R.string.unreached_change).performClick()

    assertShown(R.string.connection_url)
    assertThat(saved.server).isEqualTo(server)
  }

  @Test
  fun givenABumperLogin_whenTheServerRejectsItAtStart_thenTheBumperFormShows() {
    failure = Reason.Unauthorized

    coldStart()

    assertShown(R.string.connection_url)
    assertGone(R.string.unreached_server)
  }

  @Test
  fun givenTheServerOutOfReachAtStart_whenItRejectsTheLoginOnRetry_thenTheBumperFormShows() {
    failure = Reason.Unreachable("timeout")
    coldStart()
    failure = Reason.Unauthorized

    text(R.string.retry).performClick()

    assertShown(R.string.connection_url)
    assertGone(R.string.unreached_server)
  }

  @Test
  fun givenAServerThatHasNotAnsweredYet_whenTheAppOpens_thenItSaysConnectingWithoutTheForm() {
    held = work.Gate()

    coldStart()

    assertShown("Some Robot")
    assertShown(R.string.unreached_connecting_server)
    assertGone(R.string.connection_url)
    held!!.open()
    assertShown(R.string.home_clean_all)
  }
}
