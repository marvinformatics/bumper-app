package com.velo.bumperapp.push

import android.app.Notification
import android.app.NotificationManager
import android.provider.Settings
import com.velo.bumperapp.ui.AppTestRunner
import java.util.TimeZone
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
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

  private val zone = TimeZone.getDefault()

  @Before
  fun channels() {
    Notifier.createChannels(app)
    TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, "24")
  }

  @After
  fun zone() {
    TimeZone.setDefault(zone)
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
  fun givenARoidmiSideBrushFault_whenShown_thenItIsNamed() {
    Notifier.show(app, PushMessage.Error("job-1", 10, "r-1"), KnownRobot("Robot 2", "roidmi"))

    assertThat(shown().single().text()).isEqualTo("Side brush fault")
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
  fun givenAnUnreachableRobot_whenShown_thenSaysItStoppedAnsweringAndWhenItWasLastSeen() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Robot stopped answering")
    assertThat(underTest.text())
        .isEqualTo("It stopped answering during the clean. Last seen at 11:20.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  @Test
  fun givenAPhoneOnTheTwelveHourClock_whenAnUnreachableRobotIsShown_thenTheTimeIsInItsFormat() {
    Settings.System.putString(app.contentResolver, Settings.System.TIME_12_24, "12")

    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    assertThat(shown().single().text()).matches(".*Last seen at 11:20[\\s\\u202f]?(AM|am)\\.")
  }

  @Test
  fun givenAnUnreachableRobot_whenItAnswersAgainStillInTheClean_thenItsNotificationGoes() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    Notifier.show(app, PushMessage.Reachable("job-1", false))

    assertThat(shown()).isEmpty()
  }

  @Test
  fun givenAnUnreachableRobot_whenItAnswersAgainWithTheCleanOver_thenOnlyAnUnknownOutcomeStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    Notifier.show(app, PushMessage.Reachable("job-1", true))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Clean ended out of reach")
    assertThat(underTest.text())
        .isEqualTo(
            "It answers again, but its clean ended while it wasn't answering, so it may not have finished."
        )
    assertThat(underTest.channelId).isEqualTo(Notifier.CLEANING)
  }

  @Test
  fun givenAnUnreachableRobot_whenTheJobFinishes_thenOnlyTheFinishStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))
    Notifier.show(app, PushMessage.Reachable("job-1", false))

    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460))

    assertThat(shown().map { it.title() }).containsExactly("Cleaning finished")
  }

  @Test
  fun givenAnUnreachableRobotLastHeardAtNoKnownTime_whenShown_thenTheTextNamesNoTime() {
    Notifier.show(app, PushMessage.Unreachable("job-1", null))

    assertThat(shown().single().text()).isEqualTo("It stopped answering during the clean.")
  }

  @Test
  fun givenTwoSilencesInOneJob_whenTheRobotComesBackEachTime_thenTheSecondShowsAndGoesLikeTheFirst() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))
    Notifier.show(app, PushMessage.Reachable("job-1", false))

    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN + 3600))
    assertThat(shown().single().text())
        .isEqualTo("It stopped answering during the clean. Last seen at 12:20.")
    Notifier.show(app, PushMessage.Reachable("job-1", true))

    assertThat(shown().map { it.title() }).containsExactly("Clean ended out of reach")
  }

  @Test
  fun givenARobotBackAfterASilence_whenItsErrorFollows_thenTheErrorShows() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))
    Notifier.show(app, PushMessage.Reachable("job-1", false))

    Notifier.show(app, PushMessage.Error("job-1", 102))

    assertThat(shown().map { it.channelId }).containsExactly(Notifier.PROBLEMS)
    assertThat(shown().single().title()).isNotEqualTo("Robot stopped answering")
  }

  @Test
  fun givenAStuckRobotThatWentSilent_whenItAnswersAgainStillInTheJob_thenItsErrorStays() {
    Notifier.show(app, PushMessage.Error("job-1", 102, at = 100))
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))

    Notifier.show(app, PushMessage.Reachable("job-1", false, at = 1300))

    assertThat(shown().map { it.title() }).containsExactly(STUCK)
  }

  @Test
  fun givenAStuckRobotThatWentSilent_whenShown_thenTheErrorAndTheSilenceShowSideBySide() {
    Notifier.show(app, PushMessage.Error("job-1", 102, at = 100))

    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))

    assertThat(shown().map { it.title() })
        .containsExactlyInAnyOrder(STUCK, "Robot stopped answering")
  }

  @Test
  fun givenARobotBackWithItsJobOverAndAFault_whenTheErrorThenTheEndArrive_thenBothStay() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))

    Notifier.show(app, PushMessage.Error("job-1", 102, at = 1300))
    Notifier.show(app, PushMessage.Reachable("job-1", true, at = 1300))

    assertThat(shown().map { it.title() })
        .containsExactlyInAnyOrder(STUCK, "Clean ended out of reach")
  }

  @Test
  fun givenANewErrorDeliveredBeforeItsReachable_whenTheReachableArrives_thenTheErrorStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))
    Notifier.show(app, PushMessage.Error("job-1", 102, at = 1300))

    Notifier.show(app, PushMessage.Reachable("job-1", false, at = 1300))

    assertThat(shown().map { it.title() }).containsExactly(STUCK)
  }

  @Test
  fun givenALateUnreachable_whenItArrivesAfterItsReachable_thenItIsNotShown() {
    Notifier.show(app, PushMessage.Reachable("job-1", false, at = 1300))

    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))

    assertThat(shown()).isEmpty()
  }

  @Test
  fun givenALateUnreachable_whenItArrivesAfterTheErrorSentAgain_thenOnlyTheErrorShows() {
    Notifier.show(app, PushMessage.Error("job-1", 102, at = 1300))

    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 700))

    assertThat(shown().map { it.title() }).containsExactly(STUCK)
  }

  @Test
  fun givenAnOlderReachable_whenItArrivesAfterANewerSilence_thenTheNewerSilenceStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN, at = 2000))

    Notifier.show(app, PushMessage.Reachable("job-1", false, at = 1300))

    assertThat(shown().map { it.title() }).containsExactly("Robot stopped answering")
  }

  @Test
  fun givenATextOnlyNotification_whenShown_thenItExpandsToTheWholeText() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    assertThat(shown().single().extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        .isEqualTo("It stopped answering during the clean. Last seen at 11:20.")
  }

  @Test
  fun givenAnotherJobAnsweringAgain_whenShown_thenThisJobsProblemStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", LAST_SEEN))

    Notifier.show(app, PushMessage.Reachable("job-2", false))

    assertThat(shown().map { it.title() }).containsExactly("Robot stopped answering")
  }

  @Test
  fun givenAPushOfATypeThisAppDoesNotKnow_whenShown_thenSaysTheRobotNeedsAttention() {
    Notifier.show(app, PushMessage.Unknown("job-1", "jammed"))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Robot needs attention")
    assertThat(underTest.text()).isEqualTo("Open the app to check on it.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  @Test
  fun givenARobotSentBackToTheDock_whenShown_thenSaysSoWithTheTry() {
    Notifier.show(app, PushMessage.Docking("job-1", 102, 1, 2))

    val underTest = shown().single()
    assertThat(underTest.title()).isEqualTo("Sent back to the dock")
    assertThat(underTest.text()).isEqualTo("After: The robot is hung up on something. Try 1 of 2.")
    assertThat(underTest.channelId).isEqualTo(Notifier.PROBLEMS)
  }

  private companion object {
    const val LAST_SEEN = 1766316000L
    const val STUCK = "Robot needs help"
  }
}
