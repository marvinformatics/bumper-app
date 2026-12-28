package com.velo.bumperapp.ui

import android.net.ConnectivityManager
import android.os.Looper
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
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetwork

/** A paired phone whose hub doesn't answer when the app starts, as away from home. */
class UnreachedHubTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robots are reached through the hub") }

  @Volatile private var away = false

  @Volatile private var answer: Answer? = null

  @Volatile private var held: IdlingDispatcher.Gate? = null

  private val tries = AtomicInteger()

  private val listings = AtomicInteger()

  private val hub = FakeHub {
    if (it == "GET /api/v1/hub") held?.pass(60_000)
    if (it == "GET /api/v1/hub") tries.incrementAndGet()
    if (it == "GET /api/v1/robots") listings.incrementAndGet()
    if (away) throw IOException("connect to hub.example.test/192.0.2.7 failed")
    answer?.let {
      return@FakeHub it
    }
    when (it) {
      "GET /api/v1/robots" -> Answer(200, FakeHub.robots("map"))
      "GET /api/v1/alerts/alert-1" -> Answer(200, FakeHub.example("api", "alert"))
      else -> null
    }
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
    tries.set(0)
  }

  private fun shown() = session.state.value

  private fun elapse(seconds: Long) {
    compose.runOnUiThread { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds)) }
    settle()
  }

  private fun networkIs(id: Int) {
    compose.runOnUiThread {
      val connectivity = activity.getSystemService(ConnectivityManager::class.java)
      shadowOf(connectivity).networkCallbacks.forEach {
        it.onAvailable(ShadowNetwork.newInstance(id))
      }
    }
    settle()
  }

  private fun assertGone(id: Int) = assertGone(activity.getString(id))

  private fun assertGone(text: String) {
    settle()
    assertThat(compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes())
        .withFailMessage("\"%s\" still shown", text)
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
    assertShown(R.string.unreached_no_answer)
    assertGone("192.0.2.7")
    text(R.string.retry).assertIsDisplayed()
    text(R.string.unreached_change).assertIsDisplayed()
    assertGone(R.string.pairing_url)
    assertGone(R.string.pairing_title)
    assertStillPaired()
  }

  @Test
  fun givenTheHubOutOfReach_whenTheAppStarts_thenItGivesUpAfterTheFirstCall() {
    away = true
    listings.set(0)

    coldStart()

    assertShown(R.string.unreached_hub)
    assertThat(listings.get()).isZero()
  }

  @Test
  fun givenAHubThatHasNotAnsweredYet_whenTheAppOpens_thenItSaysConnectingAndNeverShowsTheForm() {
    held = work.Gate()
    val cold = newSession()
    newActivity()
    activity.setContent { App(cold) }
    session = cold

    assertShown(R.string.unreached_connecting_hub)
    assertShown("Robot 1")
    assertGone(R.string.pairing_url)
    compose.runOnUiThread { cold.start() }
    assertShown(R.string.unreached_connecting_hub)
    assertGone(R.string.pairing_url)
    assertGone(R.string.retry)
    text(R.string.unreached_change).assertIsDisplayed()

    held!!.open()

    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenAHubThatHasNotAnsweredYet_whenItRejectsTheToken_thenThePairingFormShows() {
    held = work.Gate()
    answer = Answer(401, """{"error":"unauthorized"}""")
    coldStart()
    assertGone(R.string.pairing_url)

    held!!.open()

    assertShown(R.string.pairing_url)
    assertGone(R.string.unreached_connecting_hub)
    assertThat(paired.hub).isNull()
  }

  @Test
  fun givenTheFormOpenedWhileConnecting_whenTheHubAnswers_thenTheFormStaysAndCancelShowsTheRobot() {
    held = work.Gate()
    paired.lanUrl = "https://hub.example.test:30843"
    coldStart()
    text(R.string.unreached_change).performClick()
    assertShown(R.string.pairing_url)
    text(R.string.pairing_pair).assertIsDisplayed()

    held!!.open()

    assertShown(R.string.pairing_url)
    text(R.string.cancel).performClick()
    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenANewPairingWhileTheOldHubHangs_whenTheOldHubAnswers_thenTheNewPairingStays() {
    held = work.Gate()
    coldStart()
    text(R.string.unreached_change).performClick()
    compose.runOnUiThread {
      session.pair(LanLogin("https://lan.example.test:30843", "owner", "secret"), "Phone")
    }
    assertShown(R.string.connection_robots)
    val fresh = paired.hub

    held!!.open()

    assertShown(R.string.connection_robots)
    assertThat(fresh).isNotEqualTo(pairing)
    assertThat(paired.hub).isEqualTo(fresh)
    assertThat(shown().device).isNull()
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
    assertThat(tries.get()).isEqualTo(1)
    text(R.string.retry).assertIsDisplayed()
    assertStillPaired()
  }

  @Test
  fun givenTheAppOpenAndOutOfReach_whenTimePasses_thenItRetriesLessAndLessOften() {
    away = true
    coldStart()

    elapse(9)
    assertThat(tries.get()).isZero()
    elapse(1)
    assertThat(tries.get()).isEqualTo(1)
    elapse(19)
    assertThat(tries.get()).isEqualTo(1)
    elapse(1)
    assertThat(tries.get()).isEqualTo(2)
    away = false
    elapse(40)

    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenTheAppInTheBackground_whenRetriesFallDue_thenNoneRunsUntilItComesBack() {
    away = true
    coldStart()

    compose.runOnUiThread { session.setForeground(false) }
    elapse(600)
    assertThat(tries.get()).isZero()
    away = false
    compose.runOnUiThread { session.setForeground(true) }

    assertShown(R.string.home_clean_all)
    assertThat(tries.get()).isEqualTo(1)
  }

  @Test
  fun givenTheOutOfReachScreen_whenTheActivityIsRecreated_thenNoRetryRuns() {
    away = true
    coldStart()
    networkIs(1)

    compose.runOnUiThread { leaveAndReturn() }
    newActivity()
    activity.setContent { App(session) }
    networkIs(1)

    assertThat(tries.get()).isEqualTo(1)
    assertShown(R.string.unreached_hub)
  }

  @Test
  fun givenTheHubOutOfReachAtStart_whenTheNetworkChanges_thenItReconnects() {
    away = true
    coldStart()
    networkIs(7)
    assertThat(tries.get()).isEqualTo(1)
    away = false

    networkIs(8)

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
    assertGone(R.string.unreached_hub)
    assertThat(paired.hub).isNotEqualTo(pairing)
    text(R.string.cancel).performClick()
    assertShown(R.string.connection_robots)
    assertGone(R.string.unreached_hub)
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
    text(R.string.cancel).performClick()
    assertShown(R.string.connection_robots)
    assertGone(R.string.home_clean_all)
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
  fun givenTheFormOpenedFromOutOfReach_whenRetriesFallDue_thenTheFormStaysUntilItCloses() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()
    away = false

    elapse(600)
    compose.runOnUiThread { leaveAndReturn() }

    assertShown(R.string.pairing_url)
    assertThat(tries.get()).isZero()
    text(R.string.cancel).performClick()
    assertShown(R.string.home_clean_all)
  }

  @Test
  fun givenTheFormOpenedFromOutOfReach_whenTheNetworkChanges_thenNoRetryRuns() {
    away = true
    coldStart()
    text(R.string.unreached_change).performClick()

    networkIs(5)

    assertThat(tries.get()).isZero()
    assertShown(R.string.pairing_url)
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

  @Test
  fun givenAnAlertCardOutOfReach_whenRetryReachesTheHub_thenTheRingShowsWhereItWas() {
    away = true
    coldStart(
        AlertTap(FakeHub.ECOVACS, "job-1", "alert-1", "Robot needs help", "Stuck", 1766316000)
    )
    assertShown(R.string.alert_out_of_reach)
    away = false

    text(R.string.retry).performClick()

    assertShown(R.string.map_hint_rooms)
    assertGone(R.string.alert_out_of_reach)
    settle()
    assertThat(
            compose
                .onAllNodes(hasText("Red ring: where it was at", substring = true))
                .fetchSemanticsNodes()
        )
        .isNotEmpty()
  }
}
