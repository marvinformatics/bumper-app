package com.velo.bumperapp.push

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import com.google.gson.JsonParser
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.hub.HubClient
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.ui.AppTestRunner
import java.nio.file.Path
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A stuck robot's push as the phone shows it: the text at once, then the picture from the hub. */
@RunWith(AppTestRunner::class)
class AlertingTest {
  private val app = RuntimeEnvironment.getApplication()
  private val manager = app.getSystemService(NotificationManager::class.java)
  private val link = HubLink("https://hub.example.test", "token-for-tests")

  @Before
  fun channels() {
    Notifier.createChannels(app)
  }

  private fun stuck(): PushMessage {
    val file = Path.of(System.getProperty("repo.root"), "contract", "push", "error_alert.json")
    val data =
        JsonParser.parseString(file.toFile().readText())
            .asJsonObject
            .getAsJsonObject("message")
            .getAsJsonObject("data")
    return PushMessage.of(data.entrySet().associate { it.key to it.value.asString })!!
  }

  private fun show(message: PushMessage, hub: FakeHub, link: HubLink? = this.link) =
      Alerting.show(app, message, null, { link }, AlertPictures({ HubClient(it, hub) }, HashMap()))

  private fun shown(): Notification = shadowOf(manager).allNotifications.single()

  private fun Notification.text() = extras.getString(Notification.EXTRA_TEXT)

  private fun Notification.picture(): Bitmap? =
      extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)

  @Test
  fun givenAStuckRobotsPush_whenShown_thenOneNotificationHasThePictureAndThePlace() {
    show(stuck(), FakeHub())

    val underTest = shown()
    assertThat(underTest.text()).isEqualTo("Stuck — Room 1 · A1")
    val picture = underTest.picture()!!
    assertThat(picture.width).isEqualTo(picture.height)
  }

  @Test
  fun givenTheHubDown_whenAStuckRobotsPushIsShown_thenTheTextStaysWithoutAPicture() {
    show(stuck(), FakeHub { FakeHub.error(502, "unreachable") })

    val underTest = shown()
    assertThat(underTest.text()).isEqualTo("Stuck")
    assertThat(underTest.picture()).isNull()
  }

  @Test
  fun givenNoHubPaired_whenAStuckRobotsPushIsShown_thenNothingIsAskedAndTheTextStays() {
    val hub = FakeHub()

    show(stuck(), hub, link = null)

    assertThat(shown().text()).isEqualTo("Stuck")
    assertThat(hub.requests).isEmpty()
  }

  @Test
  fun givenAFinishedJob_whenShown_thenTheHubIsNotAsked() {
    val hub = FakeHub()

    show(PushMessage.Finished("1700000000", 42, 2460, "did-1"), hub)

    assertThat(hub.requests).isEmpty()
  }
}
