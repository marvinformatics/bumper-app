package com.velo.bumperapp.bumper

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.EcovacsLzma
import com.velo.bumperapp.map.Geometry
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.Room
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.Overview
import com.velo.bumperapp.model.Status
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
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
    val schedules = async { callIfSupported("getSched_V2", mapOf("type" to 1)) }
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
    val current =
        read("getCachedMapInfo")
            .getAsJsonArray("info")
            ?.map { it.asJsonObject }
            ?.firstOrNull { it.int("using") == 1 } ?: return@parsed null
    val mid = current.text("mid")
    val rooms = async { rooms(mid) }
    val zones = async { zones(mid) }
    val positions = async { positions(mid) }
    RobotMap(mid, grid(mid), rooms.await(), zones.await(), positions.await())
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

  suspend fun addNoGoZone(mid: String, a: PointMm, b: PointMm) =
      call(
          "setMapSubSet",
          mapOf(
              "act" to "add",
              "mid" to mid,
              "type" to "vw",
              "value" to Geometry.zoneRectangle(a, b),
          ),
      )

  suspend fun deleteNoGoZone(mid: String, mssid: String) =
      call("setMapSubSet", mapOf("act" to "del", "mid" to mid, "type" to "vw", "mssid" to mssid))

  private val Boolean.bit
    get() = if (this) 1 else 0

  companion object {
    const val EMPTY_PIECE = "1295764014"
    private const val PARALLEL_CALLS = 4
    private const val ROOM_BYTES = 1 shl 20
  }
}
