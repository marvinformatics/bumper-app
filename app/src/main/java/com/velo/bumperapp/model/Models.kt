package com.velo.bumperapp.model

/** Where the Bumper server lives and, when it sits behind HTTP basic auth, how to log in. */
data class Server(val url: String, val user: String = "", val password: String = "") {
  override fun toString() =
      "Server(url=$url, user=$user, password=${if (password.isEmpty()) "" else "***"})"
}

/** A robot the Bumper server lists in `GetGlobalDeviceList`. */
data class Device(
    val did: String,
    val cls: String,
    val resource: String,
    val serial: String,
    val model: String,
    val nick: String,
    val online: Boolean,
) {
  val label: String
    get() = nick.ifBlank { model.ifBlank { serial } }
}

/** What the robot is doing right now. */
enum class Activity {
  CLEANING,
  PAUSED,
  RETURNING,
  CHARGING,
  DOCKED,
  IDLE,
  UNKNOWN;

  val busy: Boolean
    get() = this == CLEANING || this == PAUSED || this == RETURNING
}

/** The robot state shown on the home screen. */
data class Status(
    val activity: Activity = Activity.UNKNOWN,
    val battery: Int? = null,
    val cleanType: String? = null,
    val errors: List<Int> = emptyList(),
    val areaM2: Int? = null,
    val seconds: Int? = null,
)

/** Suction power, with the value the robot uses for it. */
enum class Suction(val value: Int) {
  QUIET(1000),
  STANDARD(0),
  MAX(1),
  MAX_PLUS(2),
}

/** Mop water flow, with the value the robot uses for it. */
enum class Water(val value: Int) {
  LOW(1),
  MEDIUM(2),
  HIGH(3),
  ULTRA(4),
}

/** A wall-clock time, read from and written to the robot as `"22:0"`. */
data class ClockTime(val hour: Int, val minute: Int) {
  val robot: String
    get() = "$hour:$minute"

  override fun toString() = "%02d:%02d".format(hour, minute)

  companion object {
    fun parse(text: String?): ClockTime? {
      val parts = text?.split(":")?.map { it.trim().toIntOrNull() } ?: return null
      val hour = parts.getOrNull(0)?.takeIf { parts.size == 2 && it in 0..23 } ?: return null
      val minute = parts[1]?.takeIf { it in 0..59 } ?: return null
      return ClockTime(hour, minute)
    }
  }
}

/** The do-not-disturb window. */
data class Dnd(val enabled: Boolean, val start: ClockTime, val end: ClockTime)

/** Robot settings; a null field is one this robot does not report. */
data class Settings(
    val suction: Suction? = null,
    val water: Water? = null,
    val mopAttached: Boolean = false,
    val passes: Int? = null,
    val dnd: Dnd? = null,
    val volume: Int? = null,
    val volumeMax: Int = 10,
    val continuousCleaning: Boolean? = null,
    val advancedMode: Boolean? = null,
    val trueDetect: Boolean? = null,
    val autoEmpty: Boolean? = null,
)

/** A part that wears out, with the key the robot uses for it. */
enum class ConsumableType(val key: String) {
  MAIN_BRUSH("brush"),
  SIDE_BRUSH("sideBrush"),
  FILTER("heap"),
  UNIT_CARE("unitCare"),
  FRAGRANCE("dModule"),
}

/** How much life a consumable has left. */
data class Consumable(val type: ConsumableType, val left: Int, val total: Int) {
  val percent: Int
    get() = if (total > 0) (left * 100 / total).coerceIn(0, 100) else 0
}

/** Lifetime cleaning totals. */
data class Totals(val areaM2: Int, val seconds: Int, val count: Int)

/**
 * A cleaning schedule; `repeat` holds one flag per weekday, Sunday first. `type` is the robot's
 * clean type: `auto` for the whole house, `spotArea` for the rooms in `rooms`, which belong to the
 * map `mid`. A new schedule has an empty `sid` until the robot stores it, and an empty `mid` until
 * rooms are picked from a map.
 */
data class Schedule(
    val sid: String,
    val enabled: Boolean,
    val repeat: String,
    val time: ClockTime,
    val type: String,
    val rooms: List<String> = emptyList(),
    val mid: String = "",
) {
  val wholeHouse: Boolean
    get() = type == WHOLE_HOUSE

  /** Runs on at least one day and, when it cleans rooms, names at least one of `visible`. */
  fun ready(visible: Collection<String>? = null): Boolean =
      '1' in repeat && (type != ROOMS || rooms.any { visible == null || it in visible })

  fun withDay(index: Int, on: Boolean) =
      copy(repeat = repeat.padEnd(DAYS, '0').replaceRange(index, index + 1, if (on) "1" else "0"))

  fun cleaningWholeHouse() = copy(type = WHOLE_HOUSE, rooms = emptyList())

  fun cleaningRooms(mssids: List<String>, map: String = mid) =
      copy(type = ROOMS, rooms = mssids, mid = map)

  companion object {
    const val WHOLE_HOUSE = "auto"
    const val ROOMS = "spotArea"
    const val DAYS = 7

    fun new(time: ClockTime) = Schedule("", true, "1".repeat(DAYS), time, WHOLE_HOUSE)
  }
}

/** The robot's Wi-Fi connection. */
data class NetInfo(val ip: String, val ssid: String, val rssi: String, val mac: String)

/** Everything the settings screen shows. */
data class Overview(
    val settings: Settings = Settings(),
    val consumables: List<Consumable> = emptyList(),
    val totals: Totals? = null,
    val schedules: List<Schedule> = emptyList(),
    val net: NetInfo? = null,
)
