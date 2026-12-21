package com.velo.bumperapp.push

/** A push the watcher sends about one cleaning job; contract/push/ holds one of each. */
sealed interface PushMessage {
  /** The cleaning job the push is about. */
  val job: String

  /** The job ended on its own, after cleaning [areaM2] square metres in [seconds]. */
  data class Finished(override val job: String, val areaM2: Int, val seconds: Int) : PushMessage

  /** The robot stopped with error [code]. */
  data class Error(override val job: String, val code: Int) : PushMessage

  /** The watcher resumed the job after error [code], on try [attempt] of [tries]. */
  data class Resumed(override val job: String, val code: Int, val attempt: Int, val tries: Int) :
      PushMessage

  /**
   * The robot stuck with error [code] on its way to the dock was sent home again, try [attempt].
   */
  data class Docking(override val job: String, val code: Int, val attempt: Int, val tries: Int) :
      PushMessage

  /** The robot is stuck with error [code] at [battery] %, too low to resume; it needs someone. */
  data class LowBattery(override val job: String, val code: Int, val battery: Int) : PushMessage

  /** The robot wasn't in a state to resume when error [code] was due a retry; it needs someone. */
  data class NotResumed(override val job: String, val code: Int) : PushMessage

  /** The robot still had error [code] after [tries] resumes; it needs someone. */
  data class GaveUp(override val job: String, val code: Int, val tries: Int) : PushMessage

  /** Reads the data of a push; null for a type or field this app does not know. */
  companion object {
    fun of(data: Map<String, String>): PushMessage? {
      val job = data["job"] ?: return null
      fun number(key: String) = data[key]?.toIntOrNull()
      return when (data["type"]) {
        "finished" ->
            Finished(job, number("area_m2") ?: return null, number("seconds") ?: return null)
        "error" -> Error(job, number("code") ?: return null)
        "resumed" ->
            Resumed(
                job,
                number("code") ?: return null,
                number("try") ?: return null,
                number("tries") ?: return null,
            )
        "docking" ->
            Docking(
                job,
                number("code") ?: return null,
                number("try") ?: return null,
                number("tries") ?: return null,
            )
        "low_battery" ->
            LowBattery(job, number("code") ?: return null, number("battery") ?: return null)
        "not_resumed" -> NotResumed(job, number("code") ?: return null)
        "gave_up" -> GaveUp(job, number("code") ?: return null, number("tries") ?: return null)
        else -> null
      }
    }
  }
}
