package com.velo.bumperapp.push

import android.content.Intent
import android.net.Uri

/** What a tapped notification hands the app; [of] checks it, since the activity is exported. */
data class AlertTap(
    val robot: String?,
    val job: String,
    val alert: String?,
    val title: String,
    val text: String,
    val at: Long?,
) {
  fun into(intent: Intent, tag: String, slot: Int): Intent =
      intent
          .setData(
              Uri.Builder()
                  .scheme(SCHEME)
                  .authority("push")
                  .appendPath(tag)
                  .appendPath(slot.toString())
                  .build()
          )
          .putExtra(ROBOT, robot)
          .putExtra(JOB, job)
          .putExtra(ALERT, alert)
          .putExtra(TITLE, title)
          .putExtra(TEXT, text)
          .apply { at?.let { putExtra(AT, it) } }

  /** [launched] skips an activity restored or reopened from recents, which would show it again. */
  companion object {
    const val SCHEME = "bumperapp-alert"
    const val MAX_TEXT = 400
    private const val MAX_ID = 80
    private val ID = Regex("[A-Za-z0-9._:-]{1,$MAX_ID}")
    private const val ROBOT = "alert.robot"
    private const val JOB = "alert.job"
    private const val ALERT = "alert.alert"
    private const val TITLE = "alert.title"
    private const val TEXT = "alert.text"
    private const val AT = "alert.at"

    fun launched(intent: Intent?, restored: Boolean): AlertTap? =
        intent
            ?.takeUnless {
              restored || it.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
            }
            ?.let(::of)

    fun of(intent: Intent?): AlertTap? =
        try {
          intent?.takeIf { it.data?.scheme == SCHEME }?.let(::read)
        } catch (_: RuntimeException) {
          null
        }

    private fun read(intent: Intent): AlertTap? {
      val job = intent.getStringExtra(JOB)?.takeIf { it.isNotBlank() } ?: return null
      val title = intent.getStringExtra(TITLE)?.takeIf { it.isNotBlank() } ?: return null
      val robot = intent.getStringExtra(ROBOT).orEmpty()
      val alert = intent.getStringExtra(ALERT).orEmpty()
      if (listOf(robot, alert).any { it.isNotEmpty() && !ID.matches(it) }) return null
      val at = intent.getLongExtra(AT, 0).takeIf { it > 0 }
      val text = intent.getStringExtra(TEXT).orEmpty()
      return AlertTap(
          robot.ifEmpty { null },
          job.take(MAX_ID),
          alert.ifEmpty { null },
          title.take(MAX_TEXT),
          text.take(MAX_TEXT),
          at,
      )
    }
  }
}
