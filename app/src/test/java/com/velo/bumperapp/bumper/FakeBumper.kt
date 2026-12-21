package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.TestLzma
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Server
import feign.Client
import feign.Request
import feign.Response
import java.util.TimeZone
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A Bumper server in memory: answers each command with `answer(cmdName, data)` and records the
 * requests.
 */
class FakeBumper(private val answer: (String, JsonObject) -> Pair<Int, String>) : Client {
  val requests: MutableList<Request> = CopyOnWriteArrayList()

  val commands: List<JsonObject>
    get() = requests.map { body(it) }.filter { it.has("cmdName") }

  override fun execute(request: Request, options: Request.Options): Response {
    requests += request
    val json = body(request)
    val name = json.get("cmdName")?.asString ?: json.get("todo").asString
    val data = json.getAsJsonObject("payload")?.getAsJsonObject("body")?.get("data")
    val (status, text) =
        answer(name, data?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject())
    return Response.builder()
        .status(status)
        .request(request)
        .headers(mapOf("Content-Type" to listOf("application/json")))
        .body(text, Charsets.UTF_8)
        .build()
  }

  fun client(server: Server = Server("http://bumper.test")) =
      BumperClient(
          server,
          this,
          clock = { 1_700_000_000_000 },
          timeZone = TimeZone.getTimeZone("GMT+05:30"),
      )

  companion object {
    val DEVICE = Device("did-1", "cls-1", "res-1", "SERIAL1", "Some Robot", "", true)

    fun ok(data: String) =
        200 to """{"ret":"ok","resp":{"body":{"code":0,"msg":"ok","data":$data}}}"""

    /** The data of a one-piece map with one room and one no-go zone, or null for other commands. */
    fun map(name: String, data: JsonObject): String? =
        when (name) {
          "getCachedMapInfo" -> """{"info":[{"mid":"mid-1","using":1}]}"""
          "getMajorMap" -> {
            val crcs = List(64) { if (it == 0) "42" else Robot.EMPTY_PIECE }
            """{"value":"${crcs.joinToString(",")}"}"""
          }
          "getMinorMap" ->
              """{"pieceValue":"${TestLzma.ecovacs(TestLzma.piece { _, _ -> MapGrid.FLOOR })}"}"""
          "getMapSet" -> """{"subsets":[{"mssid":"1"}]}"""
          "getMapSubSet" ->
              if (data.get("type").asString == "ar") """{"value":"0,0;1000,0;1000,1000"}"""
              else """{"value":"[0,0,0,100,100,100,100,0]"}"""
          "getPos_V2" -> """{"deebotPos":{"invalid":1},"chargePos":[]}"""
          else -> null
        }

    fun body(request: Request): JsonObject =
        JsonParser.parseString(String(request.body())).asJsonObject
  }
}
