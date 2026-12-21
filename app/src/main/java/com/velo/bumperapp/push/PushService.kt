package com.velo.bumperapp.push

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Receives the watcher's pushes, which carry data only, and shows them. */
class PushService : FirebaseMessagingService() {
  override fun onMessageReceived(message: RemoteMessage) {
    PushMessage.of(message.data)?.let { Notifier.show(this, it) }
  }

  override fun onNewToken(token: String) {
    FirebaseMessaging.getInstance().subscribeToTopic(Push.TOPIC)
  }
}
