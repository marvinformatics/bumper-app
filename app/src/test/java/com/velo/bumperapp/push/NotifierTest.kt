package com.velo.bumperapp.push

import android.app.Notification
import android.app.NotificationManager
import com.velo.bumperapp.ui.AppTestRunner
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Pushes as the phone shows them, in English. */
@RunWith(AppTestRunner::class)
class NotifierTest {
  private val app = RuntimeEnvironment.getApplication()
  private val manager = app.getSystemService(NotificationManager::class.java)

  @Before
  fun channels() {
    Notifier.createChannels(app)
  }

  private fun shown(): List<Notification> = shadowOf(manager).allNotifications

  private fun Notification.title() = extras.getString(Notification.EXTRA_TITLE)

  private fun Notification.text() = extras.getString(Notification.EXTRA_TEXT)

  @Test
  fun givenAFinishedJob_whenShown_thenGivesAreaAndMinutes() {
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Cleaning finished")
    assertThat(underTest.text()).isEqualTo("42 m² in 41 min")
    assertThat(underTest.channelId).isEqualTo(Notifier.CLEANING)
  }

  @Test
  fun givenAKnownErrorCode_whenShown_thenGivesItsText() {
    Notifier.show(app, PushMessage.Error("job-1", 105))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Robot needs help")
    assertThat(underTest.text()).isEqualTo("Stuck")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  @Test
  fun givenAnEcovacsCodeFromARoidmi_whenShown_thenGivesTheCodeAndTheRobotsName() {
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1"), KnownRobot("Robot 2", "roidmi"))

    val underTest = shown().single()
    assertThat(underTest.text()).isEqualTo("Error 105")
    assertThat(underTest.extras.getString(Notification.EXTRA_SUB_TEXT)).isEqualTo("Robot 2")
  }

  @Test
  fun givenTheSameJobOnTwoRobots_whenShown_thenEachHasItsOwnNotification() {
    Notifier.show(app, PushMessage.Error("job-1", 105, "did-1"))
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1"))

    assertThat(shown()).hasSize(2)
  }

  @Test
  fun givenAnUnknownErrorCode_whenShown_thenGivesTheCode() {
    Notifier.show(app, PushMessage.Error("job-1", 999))

    assertThat(shown().single().text()).isEqualTo("Error 999")
  }

  @Test
  fun givenAnErrorOnLowBattery_whenShown_thenSaysItIsStuckAndNeedsYou() {
    Notifier.show(app, PushMessage.LowBattery("job-1", 105, 14))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Stuck with low battery, needs you")
    assertThat(underTest.text()).isEqualTo("Stuck. Battery at 14%, so it wasn't resumed.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  @Test
  fun givenARobotThatStoppedCleaning_whenShown_thenSaysItWasNotResumed() {
    Notifier.show(app, PushMessage.NotResumed("job-1", 105))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Not resumed, needs you")
    assertThat(underTest.text()).isEqualTo("Stuck. It wasn't in a state to resume.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  @Test
  fun givenAnError_whenTheJobResumesThenGivesUp_thenOnlyTheLatestProblemStays() {
    Notifier.show(app, PushMessage.Error("job-1", 105))
    Notifier.show(app, PushMessage.Resumed("job-1", 105, 1, 2))
    Notifier.show(app, PushMessage.GaveUp("job-1", 105, 2))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Still stuck, needs you")
    assertThat(underTest.text()).isEqualTo("Stuck, still there. Resume tries used: 2.")
  }

  @Test
  fun givenAProblemThenTheFinish_whenShown_thenOnlyTheFinishStays() {
    Notifier.show(app, PushMessage.Resumed("job-1", 105, 1, 2))
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460))

    assertThat(shown().map { it.title() }).containsExactly("Cleaning finished")
  }

  @Test
  fun givenAnotherJobsProblem_whenAJobFinishes_thenThatProblemStays() {
    Notifier.show(app, PushMessage.Error("job-1", 105))
    Notifier.show(app, PushMessage.Finished("job-2", 42, 2460))

    assertThat(shown().map { it.title() })
        .containsExactlyInAnyOrder("Robot needs help", "Cleaning finished")
  }

  @Test
  fun givenARobotSentBackToTheDock_whenShown_thenSaysSoWithTheTry() {
    Notifier.show(app, PushMessage.Docking("job-1", 102, 1, 2))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Sent back to the dock")
    assertThat(underTest.text()).isEqualTo("After: The robot is hung up on something. Try 1 of 2.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }
}
