package com.velo.bumperapp.push

import android.content.Context
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.store.AppStore

/** Receives the watcher's pushes, which carry data only, and shows them. */
class PushService : FirebaseMessagingService() {
  override fun onMessageReceived(message: RemoteMessage) {
    val store = AppStore(this)
    PushMessage.of(message.data)?.let {
      Alerting.show(this, it, store.knownRobot(it.robot), { runCatching { store.hub }.getOrNull() })
    }
  }

  override fun onNewToken(token: String) {
    FirebaseMessaging.getInstance().subscribeToTopic(Push.TOPIC)
  }
}

/** Shows a push, then again with the picture of where the robot was when the hub has it. */
object Alerting {
  const val PICTURE_MILLIS = 15_000L

  fun show(
      context: Context,
      message: PushMessage,
      robot: KnownRobot?,
      hub: () -> HubLink?,
      pictures: AlertPictures = AlertPictures(),
  ) {
    Notifier.show(context, message, robot)
    val alert = message.alert ?: return
    val link = hub() ?: return
    val view = pictures.within(link, alert, PICTURE_MILLIS) ?: return
    if (hub()?.token != link.token) return
    Notifier.show(context, message, robot, view)
    runCatching { AlertPictureCache(context).save(alert, view.image) }
  }
}
