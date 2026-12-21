package com.velo.bumperapp.store

import android.content.Context
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.push.KnownRobot
import com.velo.bumperapp.ui.AppTestRunner
import java.security.GeneralSecurityException
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.xmlpull.v1.XmlPullParser

/** What the app keeps between launches, in the preferences file backups leave out. */
@RunWith(AppTestRunner::class)
class AppStoreTest {
  private val app = RuntimeEnvironment.getApplication()
  private val prefs = app.getSharedPreferences("bumper", Context.MODE_PRIVATE)
  private val link = HubLink("https://hub.example.test", "token-for-tests")

  private class FakeCipher(var broken: Boolean = false) : TokenCipher {
    override fun seal(plain: ByteArray) = plain.reversedArray()

    override fun open(sealed: ByteArray): ByteArray {
      if (broken) throw GeneralSecurityException("key invalidated")
      return sealed.reversedArray()
    }
  }

  @Test
  fun givenAPairing_whenKept_thenOnlyTheSealedTokenIsStoredAndItReadsBack() {
    val underTest = AppStore(app, FakeCipher())

    underTest.hub = link

    assertThat(prefs.all.values.map { it.toString() }).noneMatch { it.contains(link.token) }
    assertThat(AppStore(app, FakeCipher()).hub).isEqualTo(link)
  }

  @Test
  fun givenATokenTheKeystoreCantOpen_whenRead_thenThereIsNoPairingAndTheCiphertextIsDropped() {
    AppStore(app, FakeCipher()).hub = link
    AppStore(app, FakeCipher()).phoneId = "0123456789abcdef"
    val underTest = AppStore(app, FakeCipher(broken = true))

    assertThat(underTest.hub).isNull()
    assertThat(prefs.contains("hub.token")).isFalse()
    assertThat(prefs.contains("hub.url")).isFalse()
    assertThat(underTest.phoneId).isNull()
  }

  @Test
  fun givenTheBumperLoginOfTheAppBeforeTheHub_whenFirstStarted_thenItIsDroppedOnce() {
    val underTest = AppStore(app, FakeCipher())
    underTest.server = Server("http://bumper.test", "user", "secret")
    underTest.deviceId = "did-1"

    underTest.dropBumperOnce()
    assertThat(underTest.server).isNull()
    assertThat(underTest.deviceId).isNull()
    underTest.server = Server("http://bumper.test")
    underTest.dropBumperOnce()

    assertThat(underTest.server).isEqualTo(Server("http://bumper.test"))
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
  fun givenTheBackupRules_whenRead_thenTheyLeaveOutThePreferencesFile() {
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

    assertThat(rules[0]).containsExactly("sharedpref:bumper.xml")
    assertThat(rules[1]).containsExactly("sharedpref:bumper.xml", "sharedpref:bumper.xml")
  }
}
