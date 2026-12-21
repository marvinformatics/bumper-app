package com.velo.bumperapp.store

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.ui.SessionStore

/** The server, chosen robot and local room names, kept in app-private storage. */
class AppStore(context: Context) : SessionStore {
  private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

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

  override var deviceId: String?
    get() = prefs.getString(DEVICE, null)
    set(value) = prefs.edit { if (value == null) remove(DEVICE) else putString(DEVICE, value) }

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

  private fun roomKey(mid: String, mssid: String) = "room.$mid.$mssid"

  private companion object {
    const val FILE = "bumper"
    const val URL = "server.url"
    const val USER = "server.user"
    const val PASSWORD = "server.password"
    const val DEVICE = "device"
  }
}
