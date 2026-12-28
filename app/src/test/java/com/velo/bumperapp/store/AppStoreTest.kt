package com.velo.bumperapp.store

import android.app.NotificationManager
import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.push.AlertImage
import com.velo.bumperapp.push.AlertPictureCache
import com.velo.bumperapp.push.KnownRobot
import com.velo.bumperapp.push.Notifier
import com.velo.bumperapp.push.PushMessage
import com.velo.bumperapp.ui.AppTestRunner
import com.velo.bumperapp.ui.BumperRemote
import com.velo.bumperapp.ui.Session
import java.security.KeyStoreException
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.xmlpull.v1.XmlPullParser

/** What the app keeps between launches, in the preferences file backups leave out. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AppTestRunner::class)
class AppStoreTest {
  private val app = RuntimeEnvironment.getApplication()
  private val prefs = app.getSharedPreferences("bumper", Context.MODE_PRIVATE)
  private val link = HubLink("https://hub.example.test", "token-for-tests")

  private class FakeCipher(val failure: Exception? = null) : TokenCipher {
    override fun seal(plain: ByteArray) = plain.reversedArray()

    override fun open(sealed: ByteArray): ByteArray {
      if (failure != null) throw failure
      return sealed.reversedArray()
    }
  }

  private fun paired() {
    AppStore(app, FakeCipher()).hub = link
    AppStore(app, FakeCipher()).phoneId = "0123456789abcdef"
  }

  private val pictures = AlertPictureCache(app)

  private fun keepPicture() = pictures.save("alert-1", AlertImage(2, 2, IntArray(4)))

  @Test
  fun givenAKeptPicture_whenTheHubMovesToAnotherUrl_thenThePictureStays() {
    paired()
    keepPicture()

    AppStore(app, FakeCipher()).hub = link.copy(url = "https://public.example.test")

    assertThat(pictures.load("alert-1")).isNotNull()
  }

  @Test
  fun givenAKeptPicture_whenThePhoneIsUnpaired_thenThePictureIsDeleted() {
    paired()
    keepPicture()

    AppStore(app, FakeCipher()).hub = null

    assertThat(pictures.load("alert-1")).isNull()
  }

  @Test
  fun givenANotificationInTheShade_whenThePhoneIsUnpaired_thenItIsCancelled() {
    paired()
    val manager = app.getSystemService(NotificationManager::class.java)
    Notifier.createChannels(app)
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1", "alert-1", 1700))

    AppStore(app, FakeCipher()).hub = null

    assertThat(shadowOf(manager).allNotifications).isEmpty()
  }

  @Test
  fun givenANotificationInTheShade_whenTheHubMovesToAnotherUrl_thenItStays() {
    paired()
    val manager = app.getSystemService(NotificationManager::class.java)
    Notifier.createChannels(app)
    Notifier.show(app, PushMessage.Error("job-1", 105, "r-1", "alert-1", 1700))

    AppStore(app, FakeCipher()).hub = link.copy(url = "https://public.example.test")

    assertThat(shadowOf(manager).allNotifications).hasSize(1)
  }

  @Test
  fun givenAKeptPicture_whenPairedWithAnotherHub_thenThePictureIsDeleted() {
    paired()
    keepPicture()

    AppStore(app, FakeCipher()).hub = HubLink("https://other.example.test", "another-token")

    assertThat(pictures.load("alert-1")).isNull()
  }

  @Test
  fun givenAPairing_whenKept_thenOnlyTheSealedTokenIsStoredAndItReadsBack() {
    val underTest = AppStore(app, FakeCipher())

    underTest.hub = link

    assertThat(prefs.all.values.map { it.toString() }).noneMatch { it.contains(link.token) }
    assertThat(AppStore(app, FakeCipher()).hub).isEqualTo(link)
  }

  @Test
  fun givenAKeyThatIsGoneOrBadCiphertext_whenRead_thenThereIsNoPairingAndTheCiphertextIsDropped() {
    val gone =
        listOf(
            TokenGone("no key"),
            KeyPermanentlyInvalidatedException(),
            UnrecoverableKeyException(),
            AEADBadTagException(),
            IllegalArgumentException("bad base-64"),
        )

    gone.forEach { failure ->
      paired()
      val underTest = AppStore(app, FakeCipher(failure))

      assertThat(underTest.hub).describedAs(failure.toString()).isNull()
      assertThat(prefs.contains("hub.token")).isFalse()
      assertThat(prefs.contains("hub.url")).isFalse()
      assertThat(underTest.phoneId).isNull()
    }
  }

  @Test
  fun givenAKeystoreFailureThatMayPass_whenRead_thenItIsReportedAndTheCiphertextKept() {
    paired()
    val underTest = AppStore(app, FakeCipher(KeyStoreException("keystore busy")))

    val failure = runCatching { underTest.hub }.exceptionOrNull()

    assertThat(failure).isInstanceOf(TokenUnreadable::class.java)
    assertThat(prefs.contains("hub.token")).isTrue()
    assertThat(underTest.phoneId).isEqualTo("0123456789abcdef")
    assertThat(AppStore(app, FakeCipher()).hub).isEqualTo(link)
  }

  @Test
  fun givenTheBumperLoginOfTheAppBeforeTheHub_whenTheUpdateStarts_thenItIsKeptUntilPairing() =
      runTest {
        val underTest = AppStore(app, FakeCipher())
        underTest.server = Server("http://bumper.test", "user", "secret")
        underTest.deviceId = "did-1"
        val remote = BumperRemote({ emptyList() }, underTest) { _, _ -> error("no robot") }

        Session(backgroundScope, StandardTestDispatcher(testScheduler), underTest, remote) { null }
            .start()
        runCurrent()

        assertThat(AppStore(app, FakeCipher()).server)
            .isEqualTo(Server("http://bumper.test", "user", "secret"))
        assertThat(AppStore(app, FakeCipher()).deviceId).isEqualTo("did-1")
      }

  @Test
  fun givenNamesKeptForTwoMaps_whenListed_thenEachMapHasItsNamesAndOneCanBeForgotten() {
    val underTest = AppStore(app, FakeCipher())
    underTest.renameRoom("mid-1", "1", "Room 1")
    underTest.renameRoom("mid-1", "2", "Room 2")
    underTest.renameRoom("mid-2", "1", "Room 3")

    assertThat(underTest.keptRoomNames())
        .isEqualTo(
            mapOf(
                "mid-1" to mapOf("1" to "Room 1", "2" to "Room 2"),
                "mid-2" to mapOf("1" to "Room 3"),
            )
        )
    underTest.forgetRoomNames("mid-1")

    assertThat(underTest.keptRoomNames()).isEqualTo(mapOf("mid-2" to mapOf("1" to "Room 3")))
  }

  @Test
  fun givenListedRobots_whenAPushNamesOne_thenItsNameAndKindAreKnown() {
    val underTest = AppStore(app, FakeCipher())

    underTest.rememberRobots(
        listOf(Device("r-1", "", "", "", "model-2", "Robot 2", true, Device.ROIDMI, emptySet()))
    )

    assertThat(underTest.knownRobot("r-1")).isEqualTo(KnownRobot("Robot 2", Device.ROIDMI))
    assertThat(underTest.knownRobot("did-9")).isNull()
  }

  @Test
  fun givenTheBackupRules_whenRead_thenTheyLeaveOutThePreferencesAndTheTapSecret() {
    val rules =
        listOf(R.xml.backup_rules, R.xml.data_extraction_rules).map { id ->
          app.resources.getXml(id).use { xml ->
            buildList {
              while (xml.next() != XmlPullParser.END_DOCUMENT) {
                if (xml.eventType == XmlPullParser.START_TAG && xml.name == "exclude") {
                  add(
                      xml.getAttributeValue(null, "domain") +
                          ":" +
                          xml.getAttributeValue(null, "path")
                  )
                }
              }
            }
          }
        }

    val left = listOf("sharedpref:bumper.xml", "sharedpref:alert_tap.xml")
    assertThat(rules[0]).containsExactlyElementsOf(left)
    assertThat(rules[1]).containsExactlyElementsOf(left + left)
  }
}
