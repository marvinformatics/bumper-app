package com.velo.bumperapp.ui

import android.net.ConnectivityManager
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.push.AlertImage
import com.velo.bumperapp.push.AlertPictureCache
import com.velo.bumperapp.push.AlertTap
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import java.io.IOException
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork

/** A paired phone whose hub doesn't answer when the app starts, as away from home. */
class UnreachedHubTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robots are reached through the hub") }

  @Volatile private var away = false

  @Volatile private var answer: Answer? = null

  private val hub = FakeHub {
    if (away) throw IOException("no route to hub")
    answer?.let {
      return@FakeHub it
    }
    if (it == "GET /api/v1/robots") Answer(200, FakeHub.robots("map")) else null
  }

  private val pairing = HubLink("https://hub.example.test", "token")

  private val paired = MemoryStore(hub = pairing, deviceId = FakeHub.ECOVACS)

  override fun store() = paired

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, lan = hub, io = work, compute = work)

  private fun coldStart(tap: AlertTap? = null) {
    val cold = newSession()
    newActivity()
    activity.setContent { App(cold) }
    compose.runOnUiThread {
      cold.start()
      tap?.let(cold::openAlert)
    }
    session = cold
    settle()
  }

  private fun shown() = session.state.value

  private fun assertGone(id: Int) {
    settle()
    assertThat(compose.onAllNodes(hasText(activity.getString(id))).fetchSemanticsNodes())
        .withFailMessage("\"%s\" still shown", activity.getString(id))
        .isEmpty()
  }

  private fun assertStillPaired() {
    assertThat(paired.hub).isEqualTo(pairing)
    assertThat(paired.deviceId).isEqualTo(FakeHub.ECOVACS)
  }

  @Test
  fun givenAPairedPhoneAwayFromHome_whenTheAppStarts_thenItNamesTheRobotAndOffersARetry() {
    away = true

    coldStart()

    assertShown("Robot 1")
    assertShown(R.string.unreached_hub)
    assertShown(R.string.unreached_hub_detail)
    assertShown(activity.getString(R.string.error_unreachable, "no route to hub"))
    text(R.string.retry).assertIsDisplayed()
    text(R.string.unreached_change).assertIsDisplayed()
    assertGone(R.string.pairing_url)
    assertGone(R.string.pairing_title)
    assertStillPaired()
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenRetryIsTappedBackHome_thenTheRobotShows() {
    away = true
    coldStart()
    away = false

    text(R.string.retry).performClick()

    assertShown(R.string.home_clean_all)
    assertThat(shown().device?.did).isEqualTo(FakeHub.ECOVACS)
    assertGone(R.string.unreached_hub)
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenRetryFailsAgain_thenTheRobotStaysNamed() {
    away = true
    coldStart()

    text(R.string.retry).performClick()

    assertShown(R.string.unreached_hub)
    assertGone(R.string.pairing_url)
    assertThat(shown().connecting).isFalse()
    assertStillPaired()
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenTheAppComesBackToTheForeground_thenItReconnects() {
    away = true
    coldStart()
    away = false

    compose.runOnUiThread { leaveAndReturn() }

    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenTheNetworkComesBack_thenItReconnects() {
    away = true
    coldStart()
    away = false

    compose.runOnUiThread {
      val connectivity = activity.getSystemService(ConnectivityManager::class.java)
      shadowOf(connectivity).networkCallbacks.forEach {
        it.onAvailable(ShadowNetwork.newInstance(7))
      }
    }

    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenTheHubAnswersAnError_thenTheRobotStaysNamed() {
    answer = Answer(502, null)

    coldStart()

    assertShown(R.string.unreached_hub)
    assertShown(activity.getString(R.string.error_http, 502))
    assertStillPaired()
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenChangeConnectionIsTapped_thenTheFormShowsAndThePairingStays() {
    away = true
    coldStart()

    text(R.string.unreached_change).performClick()

    assertShown(R.string.pairing_url)
    assertGone(R.string.connection_robots)
    assertStillPaired()
    text(R.string.cancel).performClick()
    assertShown(R.string.unreached_hub)
    assertGone(R.string.pairing_url)
  }

  @Test
  fun givenTheFormOpenedFromOutOfReach_whenBackIsPressed_thenTheRobotIsNamedAgain() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()
    assertShown(R.string.pairing_url)

    compose.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }

    assertShown(R.string.unreached_hub)
    assertGone(R.string.pairing_url)
    assertThat(activity.isFinishing).isFalse()
  }

  @Test
  fun givenTheFormOpenedFromOutOfReach_whenANewPairingSucceeds_thenItsRobotsShowInstead() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()
    away = false

    compose.runOnUiThread {
      session.pair(LanLogin("https://lan.example.test:30843", "owner", "secret"), "Phone")
    }

    assertShown(R.string.connection_robots)
    assertGone(R.string.cancel)
    assertGone(R.string.unreached_hub)
    assertThat(paired.hub).isNotEqualTo(pairing)
  }

  @Test
  fun givenTheSavedRobotGone_whenRetryReachesTheHub_thenTheRobotsShowToPickFrom() {
    paired.deviceId = "did-9"
    away = true
    coldStart()
    away = false

    text(R.string.retry).performClick()

    assertShown(R.string.connection_robots)
    assertShown("Robot 1")
    assertGone(R.string.unreached_hub)
    assertGone(R.string.cancel)
  }

  @Test
  fun givenTheFormOpenedFromOutOfReach_whenANewPairingFails_thenTheOldPairingStays() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()

    compose.runOnUiThread {
      session.pair(LanLogin("https://hub.example.test:30843", "owner", "secret"), "Phone")
    }
    settle()

    assertStillPaired()
    assertShown(R.string.pairing_url)
  }

  @Test
  fun givenTheFormOpenedFromOutOfReach_whenTheAppComesBack_thenTheFormStays() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()
    away = false

    compose.runOnUiThread { leaveAndReturn() }

    assertShown(R.string.pairing_url)
    assertThat(shown().device).isNull()
  }

  @Test
  fun givenAPairedPhone_whenTheHubRejectsTheTokenAtStart_thenThePairingFormShows() {
    answer = Answer(401, """{"error":"unauthorized"}""")

    coldStart()

    assertShown(R.string.pairing_url)
    assertGone(R.string.unreached_hub)
    assertThat(paired.hub).isNull()
  }

  @Test
  fun givenAKeptPicture_whenItsAlertIsTappedOnAColdStartAwayFromHome_thenTheCardShowsItAboveTheRetry() {
    val red = 0xFFE15759.toInt()
    AlertPictureCache(activity).save("alert-9", AlertImage(4, 4, IntArray(16) { red }))
    away = true

    coldStart(
        AlertTap(FakeHub.ECOVACS, "job-1", "alert-9", "Robot needs help", "Stuck", 1766316000)
    )

    compose
        .onNodeWithContentDescription(activity.getString(R.string.alert_saved_picture))
        .assertIsDisplayed()
    assertShown("Stuck")
    assertShown(R.string.unreached_hub)
    text(R.string.retry).assertIsDisplayed()
  }
}
