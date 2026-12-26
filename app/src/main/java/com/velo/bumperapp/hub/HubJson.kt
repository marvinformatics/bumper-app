package com.velo.bumperapp.hub

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Room
import com.velo.bumperapp.map.Trace
import com.velo.bumperapp.map.TracePoint
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Consumable
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.NetInfo
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Settings
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Totals
import com.velo.bumperapp.model.Water
import com.velo.bumperapp.push.AlertSnapshot
import com.velo.bumperapp.robot.ZoneList
import java.util.Base64

/** Turns the hub's JSON into the app's model, and the model into the hub's requests. */
object HubJson {
  private const val NO_GO = "no_go"
  private val CLEAN_TYPES = mapOf("auto" to "auto", "rooms" to "spotArea", "area" to "customArea")

  fun robots(json: JsonObject): List<Device> =
      json.objects("robots").map {
        Device(
            did = it.need("id"),
            cls = "",
            resource = "",
            serial = "",
            model = it.string("model").orEmpty(),
            nick = it.string("name").orEmpty(),
            online = it.bool("online") ?: false,
            kind = it.need("kind"),
            capabilities = it.array("capabilities").mapNotNull { c -> c.stringOrNull() }.toSet(),
        )
      }

  fun status(json: JsonObject): Status {
    val activity =
        json.string("activity").let { a -> Activity.entries.find { it.name.lowercase() == a } }
            ?: Activity.UNKNOWN
    val clean = json.obj("clean")
    return Status(
        activity = activity,
        battery = json.int("battery"),
        cleanType = clean?.string("mode")?.let { CLEAN_TYPES[it] ?: it },
        errors = json.array("errors").mapNotNull { it.intOrNull() }.filter { it != 0 },
        areaM2 = clean?.int("area_m2"),
        seconds = clean?.int("seconds"),
    )
  }

  fun settings(json: JsonObject, kind: String): Settings {
    val switches = json.obj("switches")
    val off = kind != Device.ECOVACS
    return Settings(
        suction = json.string("fan")?.let { named(Suction.entries, it) },
        water = json.string("water")?.let { named(Water.entries, it) },
        mode = json.string("mode")?.let { named(CleanMode.entries, it) },
        suctions = if (off) Suction.entries else Suction.ECOVACS,
        waters = if (off) Water.entries else Water.ECOVACS,
        mopAttached = json.bool("mop_attached") ?: false,
        passes = json.int("passes"),
        dnd =
            json.obj("dnd")?.let {
              Dnd(
                  it.bool("enabled") ?: false,
                  ClockTime.parse(it.string("start")) ?: return@let null,
                  ClockTime.parse(it.string("end")) ?: return@let null,
              )
            },
        volume = json.int("volume"),
        volumeMax = json.int("volume_max") ?: Settings().volumeMax,
        continuousCleaning = switches?.bool("continuous_cleaning"),
        advancedMode = switches?.bool("advanced_mode"),
        trueDetect = switches?.bool("true_detect"),
        autoEmpty = switches?.bool("auto_empty"),
        doubleClean = json.bool("double_clean"),
    )
  }

  fun net(json: JsonObject): NetInfo? =
      json.obj("network")?.let {
        NetInfo(
            it.string("ip").orEmpty(),
            it.string("ssid").orEmpty(),
            it.string("rssi").orEmpty(),
            it.string("mac").orEmpty(),
        )
      }

  fun consumables(json: JsonObject): List<Consumable> =
      json.objects("consumables").mapNotNull {
        val type = it.string("name")?.let { name -> named(ConsumableType.entries, name) }
        type?.let { t -> Consumable(t, it.int("left") ?: 0, it.int("total") ?: 0) }
      }

  fun totals(json: JsonObject): Totals? =
      json.obj("totals")?.let {
        Totals(it.int("area_m2") ?: 0, it.int("seconds") ?: 0, it.int("count") ?: 0)
      }

  fun schedules(json: JsonObject): List<Schedule> =
      json.objects("schedules").map {
        Schedule(
            sid = it.need("id"),
            enabled = it.bool("enabled") ?: false,
            repeat = it.string("days").orEmpty(),
            time = ClockTime.parse(it.string("time")) ?: ClockTime(0, 0),
            type =
                when (val mode = it.string("mode")) {
                  "rooms" -> Schedule.ROOMS
                  "auto" -> Schedule.WHOLE_HOUSE
                  else -> mode.orEmpty()
                },
            rooms = it.array("rooms").mapNotNull { r -> r.stringOrNull() },
            mid = it.string("map").orEmpty(),
        )
      }

  fun schedule(schedule: Schedule) =
      JsonObject().apply {
        if (schedule.sid.isNotEmpty()) addProperty("id", schedule.sid)
        addProperty("enabled", schedule.enabled)
        addProperty("days", schedule.repeat)
        addProperty("time", schedule.time.toString())
        addProperty(
            "mode",
            when (schedule.type) {
              Schedule.WHOLE_HOUSE -> "auto"
              Schedule.ROOMS -> "rooms"
              else -> schedule.type
            },
        )
        add("rooms", strings(if (schedule.type == Schedule.ROOMS) schedule.rooms else emptyList()))
        addProperty("map", schedule.mid)
      }

  fun schedulesRequest(etag: String, schedules: List<Schedule>) =
      JsonObject().apply {
        addProperty("etag", etag)
        add("schedules", JsonArray().apply { schedules.forEach { add(schedule(it)) } })
      }

  fun zones(json: JsonObject): ZoneList =
      ZoneList(noGo(json.array("zones")), json.string("etag") ?: json.string("zones_etag"))

  fun zonesRequest(etag: String, zones: List<NoGoZone>) =
      JsonObject().apply {
        addProperty("etag", etag)
        add(
            "zones",
            JsonArray().apply {
              zones.forEach { zone ->
                add(
                    JsonObject().apply {
                      if (zone.mssid.isNotEmpty()) addProperty("id", zone.mssid)
                      addProperty("kind", NO_GO)
                      add("polygon_mm", points(zone.polygon))
                    }
                )
              }
            },
        )
      }

  fun positions(json: JsonObject) =
      Positions(robot = point(json.get("robot_mm")), dock = point(json.get("dock_mm")))

  fun trace(json: JsonObject) =
      Trace(
          id = json.string("trace"),
          start = json.int("start") ?: throw IllegalArgumentException("no trace start"),
          points = json.array("points").map(::tracePoint),
      )

  private fun tracePoint(element: JsonElement): TracePoint {
    val point = element.takeIf { it.isJsonArray }?.asJsonArray
    require(point != null && point.size() == 3) { "a trace point is [x, y, connected]" }
    val connected = point[2].takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
    return TracePoint(
        PointMm(
            point[0].intOrNull() ?: throw IllegalArgumentException("trace x"),
            point[1].intOrNull() ?: throw IllegalArgumentException("trace y"),
        ),
        connected?.asBoolean ?: throw IllegalArgumentException("trace connected"),
    )
  }

  fun alert(json: JsonObject) =
      AlertSnapshot(
          id = json.need("id"),
          robot = json.need("robot"),
          map = json.string("map"),
          positions = positions(json),
          robotAt = json.long("robot_at"),
      )

  /** Hub row r and column c cover x = origin_x + c × cell and y = origin_y + r × cell. */
  fun map(json: JsonObject): RobotMap {
    val cell = json.int("cell_mm")
    require(cell == MapGrid.MM_PER_CELL) { "cells of $cell mm, not ${MapGrid.MM_PER_CELL}" }
    val origin = point(json.get("origin_mm")) ?: throw IllegalArgumentException("no origin_mm")
    val width = json.int("width") ?: 0
    val height = json.int("height") ?: 0
    val cells = Base64.getDecoder().decode(json.need("cells"))
    require(width > 0 && height > 0 && cells.size == width * height) {
      "${cells.size} cells for a $width x $height map"
    }
    require(origin.x % cell == 0 && origin.y % cell == 0) { "origin_mm off the cell lines" }
    val rooms = json.objects("rooms")
    val grid = MapGrid()
    val areas = List(rooms.size) { mutableListOf<MmRect>() }
    for (r in 0 until height) {
      var c = 0
      while (c < width) {
        val value = cells[r * width + c].toInt() and 0xFF
        var end = c + 1
        while (end < width && (cells[r * width + end].toInt() and 0xFF) == value) end++
        for (k in c until end) place(grid, origin, cell, r, k, value)
        areas.getOrNull(value - FIRST_ROOM)?.let { area ->
          val rect = MmRect(origin.x + c * cell, origin.y + r * cell, origin.x + end * cell, 0)
          val above = area.indexOfFirst {
            it.left == rect.left && it.right == rect.right && it.top == rect.bottom
          }
          if (above >= 0) area[above] = area[above].copy(top = rect.bottom + cell)
          else area += rect.copy(top = rect.bottom + cell)
        }
        c = end
      }
    }
    return RobotMap(
        mid = json.need("map"),
        grid = grid,
        rooms =
            rooms.mapIndexed { i, room ->
              Room(
                  mssid = room.need("id"),
                  polygon = emptyList(),
                  center = point(room.get("center_mm")) ?: PointMm(0, 0),
                  name = room.string("name"),
                  area = areas[i],
              )
            },
        zones = noGo(json.array("zones")),
        positions = positions(json),
        zonesEtag = json.string("zones_etag"),
    )
  }

  private fun place(grid: MapGrid, origin: PointMm, cell: Int, r: Int, c: Int, value: Int) {
    val row = Math.floorDiv(origin.x, cell) + c + MapGrid.ORIGIN
    val col = Math.floorDiv(origin.y, cell) + r + MapGrid.ORIGIN
    if (row !in 0 until MapGrid.SIZE || col !in 0 until MapGrid.SIZE) return
    grid[row, col] = if (value >= FIRST_ROOM) MapGrid.FLOOR else value
  }

  private const val FIRST_ROOM = 4

  fun phones(json: JsonObject): List<Phone> =
      json.objects("phones").map {
        Phone(
            it.need("id"),
            it.string("name").orEmpty(),
            it.long("paired_at") ?: 0,
            it.long("last_used"),
        )
      }

  fun roomNames(mid: String, names: Map<String, String>) =
      JsonObject().apply {
        addProperty("map", mid)
        add("names", JsonObject().apply { names.forEach { (k, v) -> addProperty(k, v) } })
      }

  private fun noGo(zones: List<JsonElement>) =
      zones
          .mapNotNull { it.objectOrNull() }
          .filter { (it.string("kind") ?: NO_GO) == NO_GO }
          .map { NoGoZone(it.need("id"), it.array("polygon_mm").mapNotNull(::point)) }

  private fun <E : Enum<E>> named(entries: List<E>, name: String) = entries.find {
    it.name.lowercase() == name
  }

  private fun point(element: JsonElement?): PointMm? {
    val pair = element?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
    if (pair.size() != 2) return null
    return PointMm(pair[0].intOrNull() ?: return null, pair[1].intOrNull() ?: return null)
  }

  private fun points(points: List<PointMm>) =
      JsonArray().apply {
        points.forEach { p ->
          add(
              JsonArray().apply {
                add(p.x)
                add(p.y)
              }
          )
        }
      }

  private fun strings(values: List<String>) = JsonArray().apply { values.forEach(::add) }
}

internal fun JsonObject.string(key: String): String? = get(key)?.stringOrNull()

internal fun JsonObject.need(key: String): String =
    string(key) ?: throw IllegalArgumentException("no $key")

internal fun JsonObject.int(key: String): Int? = get(key)?.intOrNull()

internal fun JsonObject.long(key: String): Long? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong

internal fun JsonObject.bool(key: String): Boolean? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }?.asBoolean

internal fun JsonObject.obj(key: String): JsonObject? = get(key)?.objectOrNull()

internal fun JsonObject.array(key: String): List<JsonElement> =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray?.toList().orEmpty()

internal fun JsonObject.objects(key: String): List<JsonObject> =
    array(key).mapNotNull { it.objectOrNull() }

private fun JsonElement.objectOrNull() = takeIf { it.isJsonObject }?.asJsonObject

internal fun JsonElement.stringOrNull(): String? = takeIf {
  it.isJsonPrimitive && !it.asJsonPrimitive.isBoolean
}
    ?.asString

private fun JsonElement.intOrNull(): Int? = takeIf {
  it.isJsonPrimitive && it.asJsonPrimitive.isNumber
}
    ?.asInt
