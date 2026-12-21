package com.velo.bumperapp.ui

import android.Manifest
import com.velo.bumperapp.TestBumperApp
import com.velo.bumperapp.push.PushConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A push build asks for the notification permission once, not again on every recreation. */
@RunWith(AppTestRunner::class)
class NotificationPermissionTest {
  private val app = RuntimeEnvironment.getApplication() as TestBumperApp

  @Before
  fun pushBuild() {
    app.pushConfig = PushConfig("project", "app", "key", "sender")
  }

  @After
  fun noPush() {
    app.pushConfig = null
  }

  @Test
  fun givenAPushBuild_whenStarted_thenAsksForNotifications() {
    val underTest = Robolectric.buildActivity(MainActivity::class.java).setup().get()

    assertThat(shadowOf(underTest).lastRequestedPermission?.requestedPermissions)
        .containsExactly(Manifest.permission.POST_NOTIFICATIONS)
  }

  @Test
  fun givenAPushBuild_whenRecreated_thenDoesNotAskAgain() {
    val controller = Robolectric.buildActivity(MainActivity::class.java).setup()

    val underTest = controller.recreate().get()

    assertThat(shadowOf(underTest).lastRequestedPermission).isNull()
  }
}
