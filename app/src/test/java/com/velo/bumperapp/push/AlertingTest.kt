package com.velo.bumperapp.push

import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.provider.Settings
import com.google.gson.JsonParser
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.hub.HubClient
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.ui.AppTestRunner
import java.nio.file.Path
import java.util.TimeZone
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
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

  private fun stuck() = fixture("error_alert")

  private fun fixture(name: String): PushMessage {
    val file = Path.of(System.getProperty("repo.root"), "contract", "push", "$name.json")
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
    assertThat(underTest.text()).isEqualTo("Stuck — Room 1 · A1 · at 11:20")
    val picture = underTest.picture()!!
    assertThat(picture.width).isEqualTo(picture.height)
  }

  @Test
  fun givenAStuckRobotsPush_whenItsPictureIsShown_thenThePhoneKeepsItForTheApp() {
    show(stuck(), FakeHub())

    val kept = AlertPictureCache(app).load(stuck().alert!!)!!
    val size = AlertPicture.SPAN_CELLS * AlertPicture.SCALE
    assertThat(kept.width to kept.height).isEqualTo(size to size)
  }

  @Test
  fun givenThePhoneUnpairedWhileThePictureIsFetched_whenItArrives_thenItIsNeitherShownNorKept() {
    var asked = 0
    Alerting.show(
        app,
        stuck(),
        null,
        { link.takeIf { asked++ == 0 } },
        AlertPictures({ HubClient(it, FakeHub()) }, HashMap()),
    )

    assertThat(shown().picture()).isNull()
    assertThat(AlertPictureCache(app).load(stuck().alert!!)).isNull()
  }

  @Test
  fun givenAnUnreachableRobotsPush_whenShown_thenThePictureSaysWhenTheRobotWasThere() {
    show(fixture("unreachable"), FakeHub(alertWith { it.replace(ROBOT_AT, "$KEY 1766315160") }))

    val underTest = shown()
    assertThat(underTest.text())
        .isEqualTo(
            "It stopped answering during the clean. Last seen at 11:20. — Room 1 · A1 · at 11:06"
        )
    assertThat(underTest.picture()).isNotNull()
    assertThat(underTest.extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT).toString())
        .isEqualTo("Room 1 · A1 · at 11:06")
  }

  @Test
  fun givenAnUnreachableRobotWithNoPosition_whenShown_thenTheTextStandsAlone() {
    val noPosition = { alert: String ->
      alert.replace("[10, 20]", "null").replace(ROBOT_AT, "$KEY null")
    }
    val read = JsonParser.parseString(noPosition(FakeHub.example("api", "alert"))).asJsonObject
    assertThat(read["robot_mm"].isJsonNull && read["robot_at"].isJsonNull).isTrue()

    show(fixture("unreachable"), FakeHub(alertWith(noPosition)))

    val underTest = shown()
    assertThat(underTest.text())
        .isEqualTo("It stopped answering during the clean. Last seen at 11:20.")
    assertThat(underTest.picture()).isNull()
  }

  @Test
  fun givenAnAlertWithoutAPositionTime_whenShown_thenThePlaceStandsAlone() {
    show(stuck(), FakeHub(alertWith { it.replace("$ROBOT_AT,", "") }))

    assertThat(shown().text()).isEqualTo("Stuck — Room 1 · A1")
  }

  private fun alertWith(change: (String) -> String) = { call: String ->
    if (call == "GET /api/v1/alerts/alert-1") Answer(200, change(FakeHub.example("api", "alert")))
    else null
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

  private companion object {
    const val KEY = "\"robot_at\":"
    const val ROBOT_AT = "$KEY 1766316000"
  }
}
