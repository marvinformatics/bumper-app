package com.velo.bumperapp.ui

import android.content.Intent
import androidx.lifecycle.ViewModelProvider
import com.velo.bumperapp.push.AlertTap
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment

/** The app opened by an intent, as the system starts it: only its own notifications show a card. */
@RunWith(AppTestRunner::class)
class MainActivityTapTest {
  private val app = RuntimeEnvironment.getApplication()
  private val tap = AlertTap("r-1", "job-1", "alert-2", "Robot needs help", "Stuck", 1700)

  private fun opened(secret: String): AlertUi? {
    val intent = tap.into(Intent(app, MainActivity::class.java), "r-1/job-1", 2, secret)
    val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup()
    val session = ViewModelProvider(controller.get())[AppViewModel::class.java].session
    return session.state.value.alert.also { controller.pause().stop().destroy() }
  }

  @Test
  fun givenAnIntentFromAnotherApp_whenItOpensTheApp_thenNoCardIsShown() {
    assertThat(opened("guessed")).isNull()
  }

  @Test
  fun givenItsOwnNotification_whenItOpensTheApp_thenTheCardIsShown() {
    assertThat(opened(AlertTap.secret(app))?.tap).isEqualTo(tap)
  }
}
