package com.velo.bumperapp.push

import com.velo.bumperapp.hub.HubClient
import com.velo.bumperapp.hub.HubJson
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.model.HubLink
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * An alert's picture, the place the notification names, and when the robot was there, in Unix
 * seconds.
 */
class AlertView(val image: AlertImage, val place: AlertPlace, val at: Long? = null)

/** Reads an alert's snapshot and the robot's map from the hub's API, and draws the picture. */
class AlertPictures(
    private val client: (HubLink) -> HubClient = { HubClient(it) },
    private val maps: MutableMap<String, RobotMap> = MAPS,
) {
  fun within(hub: HubLink, id: String, millis: Long): AlertView? {
    val pool = Executors.newSingleThreadExecutor {
      Thread(it, "alert-picture").apply { isDaemon = true }
    }
    return try {
      pool.submit<AlertView?> { of(hub, id) }.get(millis, TimeUnit.MILLISECONDS)
    } catch (_: Exception) {
      null
    } finally {
      pool.shutdownNow()
    }
  }

  fun of(hub: HubLink, id: String): AlertView? {
    val hubClient = client(hub)
    val snapshot = HubJson.alert(hubClient.call { alert(id) })
    val robot = snapshot.positions.robot ?: return null
    val mid = snapshot.map ?: return null
    val map =
        maps[snapshot.robot]?.takeIf { it.mid == mid }
            ?: HubJson.map(hubClient.call { map(snapshot.robot) })
                .takeIf { it.mid == mid }
                ?.also { maps[snapshot.robot] = it }
            ?: return null
    return AlertView(
        AlertPicture.render(map, robot, snapshot.positions.dock),
        AlertPicture.place(map, robot),
        snapshot.robotAt,
    )
  }

  private companion object {
    val MAPS: MutableMap<String, RobotMap> = ConcurrentHashMap()
  }
}
