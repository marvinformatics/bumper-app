package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.google.gson.JsonParser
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
          timeZone = TimeZone.getTimeZone("America/Sao_Paulo"),
      )

  companion object {
    val DEVICE = Device("did-1", "cls-1", "res-1", "SERIAL1", "Some Robot", "", true)

    fun ok(data: String) =
        200 to """{"ret":"ok","resp":{"body":{"code":0,"msg":"ok","data":$data}}}"""

    fun body(request: Request): JsonObject =
        JsonParser.parseString(String(request.body())).asJsonObject
  }
}
