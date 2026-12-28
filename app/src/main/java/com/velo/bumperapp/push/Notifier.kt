package com.velo.bumperapp.push

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.velo.bumperapp.R
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.ui.MainActivity
import java.util.Date

/**
 * Shows pushes as notifications. A job's finish has its own notification and clears the job's
 * problem; its error, resumes and give-up replace one another, so the latest news about a problem
 * is the one on screen. Its silence has a slot of its own, cleared only by a newer answer.
 */
object Notifier {
  const val CLEANING = "cleaning"
  const val PROBLEMS = "problems"
  const val FINISHED_ID = 1
  const val PROBLEM_ID = 2
  const val SILENT_ID = 3
  const val KEPT_JOBS = 32

  fun createChannels(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(
            CLEANING,
            context.getString(R.string.push_channel_cleaning),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
    )
    manager.createNotificationChannel(
        NotificationChannel(
            PROBLEMS,
            context.getString(R.string.push_channel_problems),
            NotificationManager.IMPORTANCE_HIGH,
        )
    )
  }

  fun show(
      context: Context,
      message: PushMessage,
      robot: KnownRobot? = null,
      view: AlertView? = null,
  ) {
    val manager = NotificationManagerCompat.from(context)
    val tag = tag(message)
    val heard = Heard(context, tag)
    when (message) {
      is PushMessage.Unreachable ->
          if (heard.since(message.at)) return else heard.silent(message.at)
      is PushMessage.Reachable,
      is PushMessage.Error,
      is PushMessage.LowBattery -> if (heard.answered(message.at)) manager.cancel(tag, SILENT_ID)
      is PushMessage.Finished ->
          manager.cancel(tag, SILENT_ID).also { heard.answered(message.at ?: Long.MAX_VALUE) }
      else -> {}
    }
    if (message is PushMessage.Reachable && !message.ended) return
    if (!manager.areNotificationsEnabled()) return
    val calm = message is PushMessage.Finished || message is PushMessage.Reachable
    val (channel, id) =
        when {
          calm -> CLEANING to FINISHED_ID
          message is PushMessage.Unreachable -> PROBLEMS to SILENT_ID
          else -> PROBLEMS to PROBLEM_ID
        }
    val said = text(context, message, robot?.kind ?: Device.ECOVACS)
    val caption = view?.let { caption(context, it) }
    val text = caption?.let { context.getString(R.string.push_with_place, said, it) } ?: said
    val tap =
        AlertTap(
            message.robot.ifEmpty { null },
            message.job,
            message.alert,
            title(context, message),
            text,
            message.at ?: (System.currentTimeMillis() / 1000),
        )
    val open =
        PendingIntent.getActivity(
            context,
            "$tag/$id".hashCode(),
            tap.into(Intent(context, MainActivity::class.java), tag, id, AlertTap.secret(context))
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    val summary = if (message is PushMessage.Unreachable) caption ?: text else text
    val notification =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(context, message))
            .setContentText(text)
            .apply { robot?.let { setSubText(it.name) } }
            .apply {
              if (view != null) picture(view, summary)
              else setStyle(NotificationCompat.BigTextStyle().bigText(text))
            }
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
    try {
      manager.notify(tag, id, notification)
    } catch (_: SecurityException) {}
    if (message is PushMessage.Finished) manager.cancel(tag, PROBLEM_ID)
  }

  private class Heard(context: Context, private val tag: String) {
    private val prefs = context.getSharedPreferences("push_heard", Context.MODE_PRIVATE)

    fun since(at: Long?) = at != null && at <= time(ANSWERED)

    fun silent(at: Long?) = keep(SILENT, at ?: 0)

    fun answered(at: Long?): Boolean {
      if (at == null) return true
      if (at > time(ANSWERED)) keep(ANSWERED, at)
      return at > time(SILENT)
    }

    private fun time(kind: String) = prefs.getLong("$kind:$tag", Long.MIN_VALUE)

    private fun keep(kind: String, at: Long) {
      val turn = prefs.getLong(TURN, 0) + 1
      val edit =
          prefs.edit().putLong("$kind:$tag", at).putLong("$TOUCHED:$tag", turn).putLong(TURN, turn)
      prefs.all.keys
          .filter { it.startsWith("$TOUCHED:") && it != "$TOUCHED:$tag" }
          .sortedByDescending { prefs.getLong(it, 0) }
          .drop(KEPT_JOBS - 1)
          .map { it.substringAfter(':') }
          .forEach { old -> listOf(SILENT, ANSWERED, TOUCHED).forEach { edit.remove("$it:$old") } }
      edit.apply()
    }

    private companion object {
      const val SILENT = "silent"
      const val ANSWERED = "answered"
      const val TOUCHED = "touched"
      const val TURN = "turn"
    }
  }

  private fun caption(context: Context, view: AlertView): String? =
      listOfNotNull(
              view.place.text,
              view.at?.let { context.getString(R.string.push_place_at, time(context, it)) },
          )
          .joinToString(" · ")
          .ifEmpty { null }

  private fun time(context: Context, seconds: Long): String =
      DateFormat.getTimeFormat(context).format(Date(seconds * 1000))

  private fun NotificationCompat.Builder.picture(view: AlertView, text: String) {
    val image = view.image
    val bitmap =
        Bitmap.createBitmap(image.pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
    setLargeIcon(bitmap)
    setStyle(
        NotificationCompat.BigPictureStyle()
            .bigPicture(bitmap)
            .bigLargeIcon(null as Bitmap?)
            .setSummaryText(text)
    )
    setSilent(true)
  }

  fun tag(message: PushMessage) =
      if (message.robot.isEmpty()) message.job else "${message.robot}/${message.job}"

  private fun title(context: Context, message: PushMessage): String =
      context.getString(
          when (message) {
            is PushMessage.Finished -> R.string.push_finished_title
            is PushMessage.Error -> R.string.push_error_title
            is PushMessage.Resumed -> R.string.push_resumed_title
            is PushMessage.Docking -> R.string.push_docking_title
            is PushMessage.LowBattery -> R.string.push_low_battery_title
            is PushMessage.NotResumed -> R.string.push_not_resumed_title
            is PushMessage.GaveUp -> R.string.push_gave_up_title
            is PushMessage.Unreachable -> R.string.push_unreachable_title
            is PushMessage.Reachable -> R.string.push_ended_out_of_reach_title
            is PushMessage.Unknown -> R.string.push_unknown_title
          }
      )

  private fun text(context: Context, message: PushMessage, kind: String): String =
      when (message) {
        is PushMessage.Finished ->
            context.getString(R.string.push_finished_text, message.areaM2, message.seconds / 60)
        is PushMessage.Error -> RobotErrors.of(context, message.code, kind)
        is PushMessage.Resumed ->
            context.getString(
                R.string.push_resumed_text,
                RobotErrors.of(context, message.code, kind),
                message.attempt,
                message.tries,
            )
        is PushMessage.Docking ->
            context.getString(
                R.string.push_resumed_text,
                RobotErrors.of(context, message.code, kind),
                message.attempt,
                message.tries,
            )
        is PushMessage.LowBattery ->
            context.getString(
                R.string.push_low_battery_text,
                RobotErrors.of(context, message.code, kind),
                message.battery,
            )
        is PushMessage.NotResumed ->
            context.getString(
                R.string.push_not_resumed_text,
                RobotErrors.of(context, message.code, kind),
            )
        is PushMessage.GaveUp ->
            context.getString(
                R.string.push_gave_up_text,
                RobotErrors.of(context, message.code, kind),
                message.tries,
            )
        is PushMessage.Unreachable ->
            message.lastSeen?.let {
              context.getString(R.string.push_unreachable_text, time(context, it))
            } ?: context.getString(R.string.push_unreachable_unseen_text)
        is PushMessage.Reachable -> context.getString(R.string.push_ended_out_of_reach_text)
        is PushMessage.Unknown -> context.getString(R.string.push_unknown_text)
      }
}
