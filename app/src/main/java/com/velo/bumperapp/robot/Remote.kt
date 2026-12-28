package com.velo.bumperapp.robot

import com.velo.bumperapp.bumper.BumperClient
import com.velo.bumperapp.bumper.BumperRobot
import com.velo.bumperapp.bumper.LocalRoomNames
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.hub.HubClient
import com.velo.bumperapp.hub.HubRobot
import com.velo.bumperapp.hub.LanClient
import com.velo.bumperapp.hub.Pairing
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.push.AlertSnapshot
import feign.Client
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/** Every network call the session makes outside one robot's. Calls block. */
interface Remote {
  fun devices(link: Link): List<Device>

  fun robot(link: Link, device: Device): CleaningRobot

  fun publicUrl(hub: HubLink): String

  fun currentMap(hub: HubLink, robot: String): String?

  fun alert(hub: HubLink, id: String): AlertSnapshot

  fun uploadRoomNames(hub: HubLink, robot: String, mid: String, names: Map<String, String>)

  fun pair(login: LanLogin, phone: String): Pairing

  fun phones(login: LanLogin): List<Phone>

  fun revoke(login: LanLogin, id: String)
}

/** The [Remote] over Feign; `hub`, `lan` and `bumper` replace the HTTP client in tests. */
class Network(
    private val names: LocalRoomNames,
    private val hub: Client? = null,
    private val lan: Client? = null,
    private val bumper: Client? = null,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
) : Remote {
  override fun devices(link: Link): List<Device> =
      when (link) {
        is Link.Hub -> HubClient(link.hub, hub).robots()
        is Link.Bumper -> BumperClient(link.server, bumper).devices()
      }

  override fun robot(link: Link, device: Device): CleaningRobot =
      when (link) {
        is Link.Hub -> HubRobot(HubClient(link.hub, hub), device, io)
        is Link.Bumper ->
            BumperRobot(Robot(BumperClient(link.server, bumper), device, io, compute), names)
      }

  override fun publicUrl(hub: HubLink) = HubClient(hub, this.hub).publicUrl()

  override fun currentMap(hub: HubLink, robot: String) = HubClient(hub, this.hub).currentMap(robot)

  override fun alert(hub: HubLink, id: String) = HubClient(hub, this.hub).alert(id)

  override fun uploadRoomNames(
      hub: HubLink,
      robot: String,
      mid: String,
      names: Map<String, String>,
  ) {
    HubClient(hub, this.hub).roomNames(robot, mid, names)
  }

  override fun pair(login: LanLogin, phone: String) = LanClient(login, lan).pair(phone)

  override fun phones(login: LanLogin) = LanClient(login, lan).phones()

  override fun revoke(login: LanLogin, id: String) = LanClient(login, lan).revoke(id)
}
