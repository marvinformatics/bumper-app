package com.velo.bumperapp.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.velo.bumperapp.bumper.BumperRobot
import com.velo.bumperapp.bumper.LocalRoomNames
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.hub.Pairing
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.push.AlertPictureCache
import com.velo.bumperapp.push.AlertSnapshot
import com.velo.bumperapp.robot.Remote
import org.robolectric.RuntimeEnvironment

/** A map image for JVM tests, which can't make a real one. */
object BlankImage : ImageBitmap {
  override val width = 1
  override val height = 1
  override val colorSpace = ColorSpaces.Srgb
  override val hasAlpha = false
  override val config = ImageBitmapConfig.Argb8888

  override fun readPixels(
      buffer: IntArray,
      startX: Int,
      startY: Int,
      width: Int,
      height: Int,
      bufferOffset: Int,
      stride: Int,
  ) {}

  override fun prepareToDraw() {}
}

/** A session store in memory; room names are kept by map, as the app's preferences keep them. */
open class MemoryStore(
    override var server: Server? = null,
    override var deviceId: String? = null,
    override var hub: HubLink? = null,
) : SessionStore {
  override var lanUrl: String? = null
  override var phoneId: String? = null
  val names = mutableMapOf<String, MutableMap<String, String>>()
  var robots = emptyList<Device>()

  override fun roomNames(mid: String) = names[mid].orEmpty().toMap()

  override fun renameRoom(mid: String, mssid: String, name: String) {
    val kept = names.getOrPut(mid) { mutableMapOf() }
    if (name.isBlank()) kept.remove(mssid) else kept[mssid] = name.trim()
  }

  override fun keptRoomNames() =
      names.mapValues { it.value.toMap() }.filterValues { it.isNotEmpty() }

  override fun forgetRoomNames(mid: String) {
    names.remove(mid)
  }

  override fun rememberRobots(devices: List<Device>) {
    robots = devices
  }

  override fun robotName(id: String) = robots.find { it.did == id }?.label

  override fun keptPicture(alert: String) =
      AlertPictureCache(RuntimeEnvironment.getApplication()).load(alert)
}

/** A [Remote] that reaches only Bumper robots, the way the tests built them before the hub. */
class BumperRemote(
    private val devices: (Server) -> List<Device>,
    private val names: LocalRoomNames,
    private val robotFor: (Server, Device) -> Robot,
) : Remote {
  private fun Link.server() = (this as Link.Bumper).server

  override fun devices(link: Link) = devices(link.server())

  override fun robot(link: Link, device: Device) =
      BumperRobot(robotFor(link.server(), device), names)

  override fun publicUrl(hub: HubLink): String = error("no hub")

  override fun currentMap(hub: HubLink, robot: String): String = error("no hub")

  override fun alert(hub: HubLink, id: String): AlertSnapshot = error("no hub")

  override fun uploadRoomNames(
      hub: HubLink,
      robot: String,
      mid: String,
      names: Map<String, String>,
  ) = error("no hub")

  override fun pair(login: LanLogin, phone: String): Pairing = error("no hub")

  override fun phones(login: LanLogin): List<Phone> = error("no hub")

  override fun revoke(login: LanLogin, id: String) = error("no hub")
}
