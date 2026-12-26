package com.velo.bumperapp.push

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import com.velo.bumperapp.ui.AppTestRunner
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A job's silence after its finish: late or repeated pushes, and the times kept to order them. */
@RunWith(AppTestRunner::class)
class NotifierOrderTest {
  private val app = RuntimeEnvironment.getApplication()
  private val manager = app.getSystemService(NotificationManager::class.java)

  @Before
  fun channels() {
    Notifier.createChannels(app)
  }

  private fun titles() =
      shadowOf(manager).allNotifications.map { it.extras.getString(Notification.EXTRA_TITLE) }

  @Test
  fun givenAFinishedJob_whenALateUnreachableArrives_thenOnlyTheFinishStays() {
    Notifier.show(app, PushMessage.Reachable("job-1", false, at = 900))
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460, at = 1000))

    Notifier.show(app, PushMessage.Unreachable("job-1", 700, at = 800))

    assertThat(titles()).containsExactly(FINISHED)
  }

  @Test
  fun givenAFinishedJob_whenItsUnreachableArrivesAgain_thenOnlyTheFinishStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", 700, at = 800))
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460, at = 1000))

    Notifier.show(app, PushMessage.Unreachable("job-1", 700, at = 800))

    assertThat(titles()).containsExactly(FINISHED)
  }

  @Test
  fun givenAFinishWithoutATime_whenALateUnreachableArrives_thenOnlyTheFinishStays() {
    Notifier.show(app, PushMessage.Unreachable("job-1", 700, at = 800))
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460))

    Notifier.show(app, PushMessage.Unreachable("job-1", 700, at = 800))

    assertThat(titles()).containsExactly(FINISHED)
  }

  @Test
  fun givenAFinishedJob_whenTheNextJobGoesSilent_thenItShows() {
    Notifier.show(app, PushMessage.Finished("job-1", 42, 2460))

    Notifier.show(app, PushMessage.Unreachable("job-2", 700, at = 800))

    assertThat(titles()).contains("Robot stopped answering")
  }

  @Test
  fun givenManyJobs_whenEachLeavesItsTimes_thenOnlyTheNewestJobsAreKept() {
    repeat(Notifier.KEPT_JOBS * 3) {
      Notifier.show(app, PushMessage.Unreachable("job-$it", 700, at = 800))
      Notifier.show(app, PushMessage.Reachable("job-$it", true, at = 900))
    }
    val kept =
        app.getSharedPreferences("push_heard", Context.MODE_PRIVATE).all.keys.filter {
          ':' in it
        }

    assertThat(kept.map { it.substringAfter(':') }.toSet()).hasSize(Notifier.KEPT_JOBS)
    assertThat(kept).contains("answered:job-${Notifier.KEPT_JOBS * 3 - 1}")
    assertThat(kept).doesNotContain("answered:job-0", "silent:job-0")
  }

  private companion object {
    const val FINISHED = "Cleaning finished"
  }
}
