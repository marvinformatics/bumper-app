package com.velo.bumperapp.push

import android.app.NotificationManager
import android.content.Intent
import android.net.Uri
import com.velo.bumperapp.ui.AppTestRunner
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** What a tapped notification hands the app, and what the app refuses from other senders. */
@RunWith(AppTestRunner::class)
class AlertTapTest {
  private val app = RuntimeEnvironment.getApplication()
  private val manager = app.getSystemService(NotificationManager::class.java)

  private val underTest = AlertTap("r-1", "job-1", "alert-2", "Robot needs help", "Stuck", 1700)

  @Before
  fun channels() {
    Notifier.createChannels(app)
  }

  private val secret by lazy { AlertTap.secret(app) }

  private fun intent() = underTest.into(Intent(), "r-1/job-1", 2, secret)

  @Test
  fun givenATap_whenWrittenAndRead_thenItComesBackTheSame() {
    assertThat(AlertTap.of(intent(), secret)).isEqualTo(underTest)
  }

  @Test
  fun givenATapWithoutRobotAlertOrTime_whenRead_thenThoseAreNull() {
    val bare = AlertTap(null, "job-1", null, "Cleaning finished", "", null)

    assertThat(AlertTap.of(bare.into(Intent(), "job-1", 1, secret), secret)).isEqualTo(bare)
  }

  @Test
  fun givenAnIntentWithoutTheScheme_whenRead_thenThereIsNoTap() {
    assertThat(AlertTap.of(intent().setData(Uri.parse("https://example.test/push")), secret))
        .isNull()
    assertThat(AlertTap.of(Intent(), secret)).isNull()
    assertThat(AlertTap.of(null, secret)).isNull()
  }

  @Test
  fun givenARobotOrAlertIdThatIsNoId_whenRead_thenThereIsNoTap() {
    assertThat(AlertTap.of(intent().putExtra("alert.robot", "../hub"), secret)).isNull()
    assertThat(AlertTap.of(intent().putExtra("alert.alert", "a b"), secret)).isNull()
  }

  @Test
  fun givenAnIntentFromAnotherApp_whenRead_thenItIsNoTapWithoutThisInstallsSecret() {
    assertThat(AlertTap.of(underTest.into(Intent(), "r-1/job-1", 2, "guessed"), secret)).isNull()
    assertThat(AlertTap.of(intent(), "other")).isNull()
    assertThat(AlertTap.of(Intent(intent()).apply { removeExtra("alert.secret") }, secret)).isNull()
  }

  @Test
  fun givenTheSecret_whenAskedTwice_thenItIsTheSameAndLong() {
    assertThat(AlertTap.secret(app)).isEqualTo(secret).hasSize(64)
  }

  @Test
  fun givenIdsWithNoLetterOrDigit_whenRead_thenThereIsNoTap() {
    assertThat(AlertTap.of(intent().putExtra("alert.robot", "."), secret)).isNull()
    assertThat(AlertTap.of(intent().putExtra("alert.alert", ".."), secret)).isNull()
    assertThat(AlertTap.of(intent().putExtra("alert.robot", "-:_"), secret)).isNull()
  }

  @Test
  fun givenNoJobOrTitle_whenRead_thenThereIsNoTap() {
    assertThat(AlertTap.of(intent().putExtra("alert.job", " "), secret)).isNull()
    assertThat(AlertTap.of(intent().putExtra("alert.title", ""), secret)).isNull()
  }

  @Test
  fun givenALongText_whenRead_thenItIsCut() {
    val read = AlertTap.of(intent().putExtra("alert.text", "x".repeat(5000)), secret)

    assertThat(read!!.text).hasSize(AlertTap.MAX_TEXT)
  }

  @Test
  fun givenAnExtraOfTheWrongType_whenRead_thenThereIsNoTapAndNoCrash() {
    assertThat(AlertTap.of(intent().putExtra("alert.title", 3), secret)).isNull()
  }

  @Test
  fun givenAnActivityRestoredOrOpenedFromRecents_whenLaunched_thenTheTapIsNotShownAgain() {
    assertThat(AlertTap.launched(intent(), restored = false, secret)).isEqualTo(underTest)
    assertThat(AlertTap.launched(intent(), restored = true, secret)).isNull()
    val recents = intent().addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
    assertThat(AlertTap.launched(recents, restored = false, secret)).isNull()
  }

  @Test
  fun givenAnErrorWithAnAlert_whenShown_thenItsTapCarriesTheRobotAndTheAlert() {
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1", "alert-2", 1700))

    val tap = shadowOf(shadowOf(manager).allNotifications.single().contentIntent).savedIntent

    assertThat(AlertTap.of(tap, secret))
        .isEqualTo(AlertTap("r-1", "job-1", "alert-2", "Robot needs help", "Stuck", 1700))
  }

  @Test
  fun givenTwoNotificationsOnScreen_whenShown_thenEachOpensWithItsOwnTap() {
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1", "alert-2", 1700))
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460, "did-1", 1800))

    val intents = shadowOf(manager).allNotifications.map { shadowOf(it.contentIntent) }

    assertThat(intents.map { it.requestCode }.distinct()).hasSize(2)
    assertThat(intents.map { AlertTap.of(it.savedIntent, secret)?.robot })
        .containsExactlyInAnyOrder("r-1", "did-1")
  }
}
