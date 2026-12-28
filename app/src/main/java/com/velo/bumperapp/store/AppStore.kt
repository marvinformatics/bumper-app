package com.velo.bumperapp.store

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Base64
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.edit
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.push.AlertPictureCache
import com.velo.bumperapp.push.KnownRobot
import com.velo.bumperapp.ui.SessionStore
import java.security.MessageDigest
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException

/** The app's saved state, in preferences backups leave out; the hub token only sealed. */
class AppStore(context: Context, private val cipher: TokenCipher = KeystoreCipher()) :
    SessionStore {
  private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
  private val pictures = AlertPictureCache(context)
  private val notifications = NotificationManagerCompat.from(context)

  override var server: Server?
    get() =
        prefs.getString(URL, null)?.let {
          Server(it, prefs.getString(USER, "").orEmpty(), prefs.getString(PASSWORD, "").orEmpty())
        }
    set(value) = prefs.edit {
      if (value == null) {
        remove(URL)
        remove(USER)
        remove(PASSWORD)
      } else {
        putString(URL, value.url)
        putString(USER, value.user)
        putString(PASSWORD, value.password)
      }
    }

  override var hub: HubLink?
    get() {
      val url = prefs.getString(HUB_URL, null) ?: return null
      val sealed = prefs.getString(HUB_TOKEN, null) ?: return null
      return try {
        HubLink(url, String(cipher.open(Base64.decode(sealed, Base64.NO_WRAP)), Charsets.UTF_8))
      } catch (e: Exception) {
        if (!gone(e)) throw TokenUnreadable(e)
        hub = null
        null
      }
    }
    set(value) {
      val sealed = value?.let {
        Base64.encodeToString(cipher.seal(it.token.toByteArray()), Base64.NO_WRAP)
      }
      val pairing = value?.token?.let(::digest)
      if (pairing == null || pairing != prefs.getString(PICTURES_FOR, null)) {
        pictures.clear()
        notifications.cancelAll()
      }
      prefs.edit {
        if (pairing == null) remove(PICTURES_FOR) else putString(PICTURES_FOR, pairing)
        if (value == null || sealed == null) {
          remove(HUB_URL)
          remove(HUB_TOKEN)
          remove(PHONE_ID)
        } else {
          putString(HUB_URL, value.url)
          putString(HUB_TOKEN, sealed)
        }
      }
    }

  override var deviceId: String?
    get() = prefs.getString(DEVICE, null)
    set(value) = prefs.edit { if (value == null) remove(DEVICE) else putString(DEVICE, value) }

  override var lanUrl: String?
    get() = prefs.getString(LAN_URL, null)
    set(value) = prefs.edit { if (value == null) remove(LAN_URL) else putString(LAN_URL, value) }

  override var phoneId: String?
    get() = prefs.getString(PHONE_ID, null)
    set(value) = prefs.edit { if (value == null) remove(PHONE_ID) else putString(PHONE_ID, value) }

  private fun gone(e: Exception) =
      e is TokenGone ||
          e is KeyPermanentlyInvalidatedException ||
          e is UnrecoverableKeyException ||
          e is AEADBadTagException ||
          e is IllegalArgumentException

  override fun roomNames(mid: String): Map<String, String> {
    val prefix = roomKey(mid, "")
    return prefs.all
        .filterKeys { it.startsWith(prefix) }
        .mapNotNull { (key, value) -> (value as? String)?.let { key.removePrefix(prefix) to it } }
        .toMap()
  }

  override fun renameRoom(mid: String, mssid: String, name: String) = prefs.edit {
    if (name.isBlank()) remove(roomKey(mid, mssid)) else putString(roomKey(mid, mssid), name.trim())
  }

  override fun keptRoomNames(): Map<String, Map<String, String>> =
      prefs.all.keys
          .filter { it.startsWith(ROOM) }
          .map { it.removePrefix(ROOM).substringBeforeLast('.') }
          .distinct()
          .associateWith(::roomNames)

  override fun forgetRoomNames(mid: String) {
    val prefix = roomKey(mid, "")
    prefs.edit { prefs.all.keys.filter { it.startsWith(prefix) }.forEach(::remove) }
  }

  override fun rememberRobots(devices: List<Device>) = prefs.edit {
    devices.forEach {
      putString("$ROBOT${it.did}.name", it.label)
      putString("$ROBOT${it.did}.kind", it.kind)
    }
  }

  override fun robotName(id: String) = knownRobot(id)?.name

  override fun keptPicture(alert: String) = pictures.load(alert)

  fun knownRobot(id: String): KnownRobot? {
    val name = prefs.getString("$ROBOT$id.name", null) ?: return null
    return KnownRobot(name, prefs.getString("$ROBOT$id.kind", null) ?: Device.ECOVACS)
  }

  private fun roomKey(mid: String, mssid: String) = "$ROOM$mid.$mssid"

  private fun digest(token: String) =
      MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") {
        "%02x".format(it)
      }

  private companion object {
    const val FILE = "bumper"
    const val URL = "server.url"
    const val USER = "server.user"
    const val PASSWORD = "server.password"
    const val DEVICE = "device"
    const val HUB_URL = "hub.url"
    const val HUB_TOKEN = "hub.token"
    const val LAN_URL = "hub.lan"
    const val PHONE_ID = "hub.phone"
    const val PICTURES_FOR = "hub.pictures"
    const val ROOM = "room."
    const val ROBOT = "robot."
  }
}
