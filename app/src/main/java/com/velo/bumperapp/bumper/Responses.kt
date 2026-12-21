package com.velo.bumperapp.bumper

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.map.Geometry
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Consumable
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.NetInfo
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Settings
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Totals
import com.velo.bumperapp.model.Water

/** Turns Bumper and robot responses into the app's model. */
object Responses {

  fun devices(response: JsonObject): List<Device> =
      response.arrayOfObjects("devices").map {
        Device(
            did = it.text("did"),
            cls = it.text("class"),
            resource = it.text("resource"),
            serial = it.text("name"),
            model = it.text("deviceName"),
            nick = it.text("nick"),
            online = it.int("status") == 1,
        )
      }

  /**
   * Combines `getCleanInfo_V2`, `getChargeState`, `getBattery`, `getError` and `getStats`; the
   * optional ones are null when the robot did not answer them.
   */
  fun status(
      cleanInfo: JsonObject,
      charge: JsonObject?,
      battery: JsonObject?,
      error: JsonObject?,
      stats: JsonObject?,
  ): Status {
    val cleanState = cleanInfo.obj("cleanState")
    val batteryValue = battery?.intOrNull("value")
    val activity =
        when (cleanInfo.text("state")) {
          "clean" ->
              if (cleanState?.text("motionState") == "pause") Activity.PAUSED else Activity.CLEANING
          "goCharging" -> Activity.RETURNING
          "idle" ->
              when {
                charge?.flag("isCharging") == true && batteryValue != 100 -> Activity.CHARGING
                charge?.text("mode") == "slot" -> Activity.DOCKED
                else -> Activity.IDLE
              }
          else -> Activity.UNKNOWN
        }
    return Status(
        activity = activity,
        battery = batteryValue,
        cleanType = cleanState?.obj("content")?.text("type")?.ifBlank { null },
        errors = error?.get("code")?.ints().orEmpty().filter { it != 0 },
        areaM2 = stats?.intOrNull("area")?.takeIf { activity.busy },
        seconds = stats?.intOrNull("time")?.takeIf { activity.busy },
    )
  }

  fun settings(
      speed: JsonObject?,
      water: JsonObject?,
      cleanCount: JsonObject?,
      block: JsonObject?,
      volume: JsonObject?,
      breakPoint: JsonObject?,
      advancedMode: JsonObject?,
      trueDetect: JsonObject?,
      autoEmpty: JsonObject?,
  ) =
      Settings(
          suction = speed?.intOrNull("speed")?.let { v -> Suction.entries.find { it.value == v } },
          water = water?.intOrNull("amount")?.let { v -> Water.entries.find { it.value == v } },
          mopAttached = water?.flag("enable") == true,
          passes = cleanCount?.intOrNull("count"),
          dnd =
              block?.let {
                Dnd(
                    it.flag("enable") == true,
                    ClockTime.parse(it.text("start")) ?: ClockTime(22, 0),
                    ClockTime.parse(it.text("end")) ?: ClockTime(8, 0),
                )
              },
          volume = volume?.intOrNull("volume"),
          volumeMax = volume?.intOrNull("total") ?: 10,
          continuousCleaning = breakPoint?.flag("enable"),
          advancedMode = advancedMode?.flag("enable"),
          trueDetect = trueDetect?.flag("enable"),
          autoEmpty = autoEmpty?.flag("enable"),
      )

  fun consumables(lifeSpan: JsonElement?): List<Consumable> =
      lifeSpan.objects().mapNotNull { o ->
        ConsumableType.entries
            .find { it.key == o.text("type") }
            ?.let { Consumable(it, o.int("left"), o.int("total")) }
      }

  fun totals(o: JsonObject) = Totals(o.int("area"), o.int("time"), o.int("count"))

  fun schedules(sched: JsonElement?): List<Schedule> =
      sched.objects().map { o ->
        val plan = plan(o)?.obj("content")
        val type = plan?.text("type").orEmpty()
        Schedule(
            sid = o.text("sid"),
            enabled = o.flag("enable") == true,
            repeat = o.text("repeat"),
            time = ClockTime(o.int("hour"), o.int("minute")),
            type = type,
            rooms =
                if (type == Schedule.ROOMS)
                    plan?.text("value").orEmpty().split(",").filter {
                      it.isNotBlank()
                    }
                else emptyList(),
            mid = o.text("mid"),
        )
      }

  /** The plan inside a schedule's `content.jsonStr`, which the robot stores as a JSON string. */
  fun plan(schedule: JsonObject): JsonObject? =
      schedule.obj("content")?.text("jsonStr")?.let {
        runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
      }

  fun netInfo(o: JsonObject) = NetInfo(o.text("ip"), o.text("ssid"), o.text("rssi"), o.text("mac"))

  /** `getPos_V2`: `deebotPos` is an object, `chargePos` an array of them. */
  fun positions(o: JsonObject): Positions {
    fun point(p: JsonObject?) =
        p?.takeIf { it.int("invalid") == 0 }?.let { PointMm(it.int("x"), it.int("y")) }
    val dock = o.get("chargePos")
    return Positions(
        robot = point(o.obj("deebotPos")),
        dock =
            point(
                if (dock?.isJsonArray == true) dock.objects().firstOrNull() else o.obj("chargePos")
            ),
    )
  }

  fun center(o: JsonObject): PointMm? = Geometry.parsePoint(o.text("center"))

  private fun JsonObject.arrayOfObjects(key: String) = get(key).objects()

  private fun JsonElement?.objects(): List<JsonObject> =
      (this as? JsonArray)?.filter { it.isJsonObject }?.map { it.asJsonObject }.orEmpty()

  private fun JsonElement.ints(): List<Int> =
      (this as? JsonArray)?.mapNotNull { it.asString.toIntOrNull() }.orEmpty()
}
