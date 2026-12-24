package com.velo.bumperapp.hub

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import feign.Client
import feign.Request
import feign.Response
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList

/** One answer of the fake hub: a status, a body and any headers. */
data class Answer(val status: Int, val body: String?, val headers: Map<String, String> = emptyMap())

/** A hub serving the `contract/` examples; `answer` overrides a call such as `GET /api/v1/hub`. */
class FakeHub(private val answer: (String) -> Answer? = { null }) : Client {
  val requests: MutableList<Request> = CopyOnWriteArrayList()

  val calls: List<String>
    get() = requests.map { call(it) }

  override fun execute(request: Request, options: Request.Options): Response {
    requests += request
    val (status, body, headers) =
        answer(call(request)) ?: contract(call(request)) ?: Answer(404, UNSUPPORTED)
    return Response.builder()
        .status(status)
        .request(request)
        .headers((headers + ("Content-Type" to "application/json")).mapValues { listOf(it.value) })
        .apply { if (body != null) body(body, Charsets.UTF_8) }
        .build()
  }

  fun bodies(call: String): List<JsonObject> =
      requests
          .filter { call(it) == call }
          .map { JsonParser.parseString(String(it.body())).asJsonObject }

  private fun contract(call: String): Answer? {
    val (method, path) = call.split(" ", limit = 2)
    if (path == "/api/v1/hub") return ok("hub")
    if (path == "/api/v1/robots") return Answer(200, ROBOTS)
    if (call == "GET /api/v1/alerts/alert-1") return ok("alert")
    if (call == "POST /lan/v1/pair") return Answer(201, example("lan", "pair_response"))
    if (call == "GET /lan/v1/phones") return ok("phones", "lan")
    if (method == "DELETE" && path.startsWith("/lan/v1/phones/")) return Answer(204, null)
    val (robot, rest) =
        Regex("/api/v1/robots/([^/]+)/(.+)").matchEntire(path)?.destructured ?: return null
    val roidmi = robot == ROIDMI
    return when {
      rest == "status" || method == "POST" && (rest == "clean" || rest in CONTROLS) ->
          ok(if (roidmi) "roidmi_status" else "status")
      rest == "settings" -> ok(if (roidmi) "roidmi_settings" else "settings")
      roidmi && rest == "map" -> ok("map")
      roidmi && rest in setOf("positions", "trace") -> ok("roidmi_$rest")
      roidmi -> null
      rest == "consumables" || rest.endsWith("/reset") -> ok("consumables")
      rest == "map" -> ok("map")
      rest == "positions" -> ok("positions")
      rest == "trace" -> ok("trace")
      rest == "zones" -> ok("zones")
      rest == "schedules" -> ok("schedules")
      rest == "room-names" || rest.startsWith("rooms/") -> ok("room_names")
      else -> null
    }
  }

  companion object {
    const val ECOVACS = "did-1"
    const val ROIDMI = "r-1"
    const val UNSUPPORTED = """{"error":"unsupported","detail":null}"""
    private val CONTROLS = setOf("pause", "resume", "stop", "dock", "locate")
    private val root = Path.of(System.getProperty("repo.root"), "contract")

    val ROBOTS: String = robots()

    fun robots(vararg roidmiCapabilities: String): String =
        JsonParser.parseString(example("api", "robots"))
            .asJsonObject
            .also {
              it.getAsJsonArray("robots")
                  .add(
                      JsonParser.parseString(
                          """{"id":"$ROIDMI","kind":"roidmi","name":"Robot 2","model":"model-2",
                            "online":true,"capabilities":
                            ${roidmiCapabilities.joinToString(",", "[", "]") { c -> "\"$c\"" }}}"""
                      )
                  )
            }
            .toString()

    fun example(api: String, name: String): String =
        root.resolve(api).resolve("v1").resolve("$name.json").toFile().readText()

    fun ok(name: String, api: String = "api") = Answer(200, example(api, name))

    fun error(status: Int, code: String, detail: String? = null) =
        Answer(status, """{"error":"$code","detail":${detail?.let { "\"$it\"" }}}""")

    fun call(request: Request) = "${request.httpMethod()} ${URI(request.url()).path}"
  }
}
