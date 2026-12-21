package com.velo.bumperapp.bumper

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.Corner
import com.velo.bumperapp.map.EcovacsLzma
import com.velo.bumperapp.map.Geometry
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Room
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** One robot behind the Bumper server: reads its state and map and sends it commands. */
class Robot(
    private val client: BumperClient,
    val device: Device,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val compute: CoroutineDispatcher = Dispatchers.Default,
    private val newSid: () -> String = { "${System.currentTimeMillis()}${Random.nextInt(10)}" },
) {
  private val inFlight = Semaphore(PARALLEL_CALLS)

  private suspend fun call(name: String, data: Any = emptyMap<String, Any>()): JsonElement? =
      inFlight.withPermit {
        withContext(io) { client.command(device, name, data) }
      }

  private suspend fun read(name: String, data: Any = emptyMap<String, Any>()): JsonObject =
      call(name, data)?.takeIf { it.isJsonObject }?.asJsonObject
          ?: throw BumperException(Reason.Robot(name, "no data"))

  /** Reads a value this robot model may not support; a refusal by the robot gives null. */
  private suspend fun readIfSupported(name: String, data: Any = emptyMap<String, Any>()) =
      try {
        read(name, data)
      } catch (e: BumperException) {
        if (e.reason is Reason.Robot) null else throw e
      }

  private suspend fun callIfSupported(name: String, data: Any) =
      try {
        call(name, data)
      } catch (e: BumperException) {
        if (e.reason is Reason.Robot) null else throw e
      }

  /**
   * Runs a read, parsing and decoding on `compute`; a response the parsers cannot handle becomes a
   * [Reason.BadResponse].
   */
  private suspend fun <T> parsed(block: suspend CoroutineScope.() -> T): T =
      try {
        withContext(compute, block)
      } catch (e: BumperException) {
        throw e
      } catch (e: CancellationException) {
        throw e
      } catch (e: IOException) {
        throw BumperException(Reason.BadResponse(e.toString()), e)
      } catch (e: RuntimeException) {
        throw BumperException(Reason.BadResponse(e.toString()), e)
      }

  suspend fun status(): Status = parsed {
    val clean = async { read("getCleanInfo_V2") }
    val charge = async { readIfSupported("getChargeState") }
    val battery = async { readIfSupported("getBattery") }
    val error = async { readIfSupported("getError") }
    val stats = async { readIfSupported("getStats") }
    Responses.status(clean.await(), charge.await(), battery.await(), error.await(), stats.await())
  }

  suspend fun overview(): Overview = parsed {
    val reads =
        listOf(
                "getSpeed",
                "getWaterInfo",
                "getCleanCount",
                "getBlock",
                "getVolume",
                "getBreakPoint",
                "getAdvancedMode",
                "getTrueDetect",
                "getAutoEmpty",
            )
            .map { async { readIfSupported(it) } }
    val life = async { callIfSupported("getLifeSpan", ConsumableType.entries.map { it.key }) }
    val totals = async { readIfSupported("getTotalStats") }
    val schedules = async { callIfSupported(GET_SCHEDULES, SCHEDULES_QUERY) }
    val net = async { readIfSupported("getNetInfo") }
    val s = reads.awaitAll()
    Overview(
        settings = Responses.settings(s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7], s[8]),
        consumables = Responses.consumables(life.await()),
        totals = totals.await()?.let(Responses::totals),
        schedules = Responses.schedules(schedules.await()),
        net = net.await()?.let(Responses::netInfo),
    )
  }

  /** The map in use, or null when the robot has not built one yet. */
  suspend fun map(): RobotMap? = parsed {
    val mid = mapInUse() ?: return@parsed null
    val rooms = async { rooms(mid) }
    val zones = async { zones(mid) }
    val positions = async { positions(mid) }
    RobotMap(mid, grid(mid), rooms.await(), zones.await(), positions.await())
  }

  private suspend fun mapInUse(): String? =
      read("getCachedMapInfo")
          .getAsJsonArray("info")
          ?.map { it.asJsonObject }
          ?.firstOrNull { it.int("using") == 1 }
          ?.text("mid")

  /** Stores a new schedule on the robot, for its rooms' map or else the map in use. */
  suspend fun addSchedule(schedule: Schedule) {
    val mid =
        schedule.mid.ifEmpty { null }
            ?: parsed { mapInUse() }
            ?: throw BumperException(Reason.NoMap)
    val data =
        JsonObject().apply {
          addProperty("act", "add")
          addProperty("sid", newSid())
          addProperty("mid", mid)
          addProperty("trigger", "app")
          addProperty("state", 0)
          add("content", JsonObject().apply { addProperty("name", "clean") })
        }
    call(SET_SCHEDULE, edited(data, null, schedule))
  }

  /** Writes the fields that differ from `original` to `edited` over the robot's current copy. */
  suspend fun editSchedule(original: Schedule, edited: Schedule) {
    val current =
        parsed { schedulesAsStored().firstOrNull { it.text("sid") == original.sid } }
            ?: throw BumperException(Reason.ScheduleGone)
    val data = current.deepCopy().apply { addProperty("act", "mod") }
    call(SET_SCHEDULE, edited(data, original, edited))
  }

  suspend fun deleteSchedule(sid: String) = call(SET_SCHEDULE, mapOf("act" to "del", "sid" to sid))

  private suspend fun schedulesAsStored(): List<JsonObject> =
      call(GET_SCHEDULES, SCHEDULES_QUERY)
          ?.takeIf { it.isJsonArray }
          ?.asJsonArray
          ?.mapNotNull {
            it.takeIf { it.isJsonObject }?.asJsonObject
          } ?: throw BumperException(Reason.Robot(GET_SCHEDULES, "no schedules"))

  /** `data` with the fields of `after` that differ from `before`; a new schedule sets them all. */
  private fun edited(data: JsonObject, before: Schedule?, after: Schedule): JsonObject {
    if (before?.enabled != after.enabled) data.addProperty("enable", after.enabled.bit)
    if (before?.repeat != after.repeat) data.addProperty("repeat", after.repeat)
    if (before?.time != after.time) {
      data.addProperty("hour", after.time.hour)
      data.addProperty("minute", after.time.minute)
    }
    if (before == null || before.type != after.type || before.rooms != after.rooms) {
      val content =
          data.obj("content")
              ?: JsonObject().also {
                it.addProperty("name", "clean")
                data.add("content", it)
              }
      content.addProperty("jsonStr", ScheduleJson.plan(Responses.plan(data), after).toString())
    }
    return data
  }

  private suspend fun grid(mid: String): MapGrid = coroutineScope {
    val crcs = read("getMajorMap", mapOf("mid" to mid, "type" to "ol")).text("value").split(",")
    val grid = MapGrid()
    crcs
        .withIndex()
        .filter { it.value.trim() != EMPTY_PIECE }
        .map { (index, _) ->
          async {
            val piece =
                read("getMinorMap", mapOf("mid" to mid, "pieceIndex" to index, "type" to "ol"))
            index to EcovacsLzma.decode(piece.text("pieceValue"))
          }
        }
        .awaitAll()
        .forEach { (index, cells) -> grid.place(index, cells) }
    grid
  }

  private suspend fun rooms(mid: String): List<Room> =
      subsets(mid, "ar").map { o ->
        val raw = o.text("value")
        val text = if (o.int("compress") == 1) String(EcovacsLzma.decode(raw, ROOM_BYTES)) else raw
        val polygon = Geometry.parseRoom(text)
        Room(o.text("mssid"), polygon, Responses.center(o) ?: Geometry.centroid(polygon))
      }

  suspend fun zones(mid: String): List<NoGoZone> = parsed {
    subsets(mid, "vw").map { NoGoZone(it.text("mssid"), Geometry.parseZone(it.text("value"))) }
  }

  private suspend fun subsets(mid: String, type: String): List<JsonObject> = coroutineScope {
    val set = read("getMapSet", mapOf("mid" to mid, "type" to type))
    val msid = set.text("msid")
    set.getAsJsonArray("subsets")
        ?.map { it.asJsonObject.text("mssid") }
        .orEmpty()
        .map { mssid ->
          async {
            val request = mutableMapOf("mid" to mid, "mssid" to mssid, "type" to type)
            if (msid.isNotBlank()) request["msid"] = msid
            read("getMapSubSet", request).apply { addProperty("mssid", mssid) }
          }
        }
        .awaitAll()
  }

  suspend fun positions(mid: String): Positions = parsed {
    Responses.positions(
        read("getPos_V2", mapOf("mid" to mid, "type" to listOf("chargePos", "deebotPos")))
    )
  }

  suspend fun cleanAll() = clean(mapOf("type" to "auto"))

  suspend fun cleanRooms(mssids: Collection<String>) =
      clean(mapOf("type" to "spotArea", "value" to mssids.joinToString(",")))

  suspend fun cleanZone(a: PointMm, b: PointMm) =
      clean(mapOf("type" to "customArea", "value" to Geometry.customArea(a, b)))

  private suspend fun clean(content: Map<String, String>) =
      call("clean_V2", mapOf("act" to "start", "content" to content))

  suspend fun pause() = call("clean_V2", mapOf("act" to "pause"))

  suspend fun resume() = call("clean_V2", mapOf("act" to "resume"))

  suspend fun stop() = call("clean_V2", mapOf("act" to "stop"))

  suspend fun returnToDock() = call("charge", mapOf("act" to "go"))

  suspend fun locate() = call("playSound")

  suspend fun setSuction(suction: Suction) = call("setSpeed", mapOf("speed" to suction.value))

  suspend fun setWater(water: Water) = call("setWaterInfo", mapOf("amount" to water.value))

  suspend fun setPasses(count: Int) = call("setCleanCount", mapOf("count" to count))

  suspend fun setDnd(dnd: Dnd) =
      call(
          "setBlock",
          mapOf("enable" to dnd.enabled.bit, "start" to dnd.start.robot, "end" to dnd.end.robot),
      )

  suspend fun setVolume(volume: Int) = call("setVolume", mapOf("volume" to volume))

  suspend fun setContinuousCleaning(on: Boolean) = call("setBreakPoint", mapOf("enable" to on.bit))

  suspend fun setAdvancedMode(on: Boolean) = call("setAdvancedMode", mapOf("enable" to on.bit))

  suspend fun setTrueDetect(on: Boolean) = call("setTrueDetect", mapOf("enable" to on.bit))

  suspend fun setAutoEmpty(on: Boolean) = call("setAutoEmpty", mapOf("enable" to on.bit))

  suspend fun resetConsumable(type: ConsumableType) =
      call("resetLifeSpan", mapOf("type" to type.key))

  suspend fun mapInUseId(): String? = parsed { mapInUse() }

  suspend fun addNoGoZone(mid: String, rect: MmRect): String? {
    val value = Geometry.zoneRectangle(rect.at(Corner.BOTTOM_LEFT), rect.at(Corner.TOP_RIGHT))
    val answer =
        call("setMapSubSet", mapOf("act" to "add", "mid" to mid, "type" to "vw", "value" to value))
    return answer?.takeIf { it.isJsonObject }?.asJsonObject?.text("mssid")?.ifBlank { null }
  }

  suspend fun deleteNoGoZone(mid: String, mssid: String) {
    call("setMapSubSet", mapOf("act" to "del", "mid" to mid, "type" to "vw", "mssid" to mssid))
  }

  private val Boolean.bit
    get() = if (this) 1 else 0

  companion object {
    const val EMPTY_PIECE = "1295764014"
    private const val PARALLEL_CALLS = 4
    private const val ROOM_BYTES = 1 shl 20
    private const val GET_SCHEDULES = "getSched_V2"
    private const val SET_SCHEDULE = "setSched_V2"
    private val SCHEDULES_QUERY = mapOf("type" to 1)
  }
}
