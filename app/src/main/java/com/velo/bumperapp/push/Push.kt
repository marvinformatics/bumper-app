package com.velo.bumperapp.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.velo.bumperapp.BuildConfig

/**
 * The Firebase project the build found in google-services.json. Builds without that file have none,
 * and then the app gets no pushes.
 */
data class PushConfig(
    val projectId: String,
    val appId: String,
    val apiKey: String,
    val senderId: String,
) {
  /** The config of this build, when it has one. */
  companion object {
    fun ofBuild(): PushConfig? =
        of(
            BuildConfig.PUSH_PROJECT_ID,
            BuildConfig.PUSH_APP_ID,
            BuildConfig.PUSH_API_KEY,
            BuildConfig.PUSH_SENDER_ID,
        )

    fun of(projectId: String, appId: String, apiKey: String, senderId: String): PushConfig? =
        if (listOf(projectId, appId, apiKey, senderId).any(String::isBlank)) null
        else PushConfig(projectId, appId, apiKey, senderId)
  }
}

/** Starts Firebase by hand from [PushConfig] and listens to the watcher's topic. */
object Push {
  const val TOPIC = "bumper-cleaning"

  fun start(context: Context, config: PushConfig) {
    Notifier.createChannels(context)
    val options =
        FirebaseOptions.Builder()
            .setProjectId(config.projectId)
            .setApplicationId(config.appId)
            .setApiKey(config.apiKey)
            .setGcmSenderId(config.senderId)
            .build()
    if (FirebaseApp.getApps(context).isEmpty()) FirebaseApp.initializeApp(context, options)
    FirebaseMessaging.getInstance().subscribeToTopic(TOPIC)
  }
}
