package com.velo.bumperapp.bumper

import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Server
import feign.Client
import feign.Feign
import feign.FeignException
import feign.Request
import feign.Retryer
import feign.auth.BasicAuthRequestInterceptor
import feign.codec.DecodeException
import feign.gson.GsonDecoder
import feign.gson.GsonEncoder
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/** Talks to a Bumper server: lists its robots and sends them commands. Calls block. */
class BumperClient(
    server: Server,
    client: Client? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val timeZone: TimeZone = TimeZone.getDefault(),
) {
  private val api: BumperApi =
      Feign.builder()
          .apply { if (client != null) client(client) }
          .encoder(GsonEncoder(GSON))
          .decoder(GsonDecoder(GSON))
          .retryer(Retryer.NEVER_RETRY)
          .options(Request.Options(10, TimeUnit.SECONDS, 40, TimeUnit.SECONDS, true))
          .apply {
            if (server.user.isNotEmpty()) {
              requestInterceptor(
                  BasicAuthRequestInterceptor(server.user, server.password, Charsets.UTF_8)
              )
            }
          }
          .target(BumperApi::class.java, server.url.trimEnd('/'))

  fun devices(): List<Device> = Responses.devices(call { api.appSvr(AppRequest(DEVICE_LIST)) })

  /** Sends `name` with `data` to the robot and returns the response's `data`. */
  fun command(device: Device, name: String, data: Any = emptyMap<String, Any>()): JsonElement? {
    val now = clock()
    val request =
        CommandRequest(
            cmdName = name,
            payload =
                Payload(
                    Header(ts = now.toString(), tzm = timeZone.getOffset(now) / 60_000),
                    Body(data),
                ),
            toId = device.did,
            toRes = device.resource,
            toType = device.cls,
        )
    val response = call { api.devManager(request) }
    if (response.text("ret") != "ok") {
      val detail = response.text("debug").ifBlank { response.text("error") }
      throw BumperException(Reason.Robot(name, detail))
    }
    val body =
        response.obj("resp")?.obj("body")
            ?: throw BumperException(Reason.Robot(name, "empty response"))
    val code = body.int("code")
    if (code != 0) throw BumperException(Reason.Robot(name, "${body.text("msg")} ($code)"))
    return body.get("data")
  }

  private fun call(block: () -> JsonObject?): JsonObject =
      try {
        block() ?: throw BumperException(Reason.BadResponse("empty body"))
      } catch (e: DecodeException) {
        throw BumperException(Reason.BadResponse(e.message.orEmpty()), e)
      } catch (e: FeignException) {
        throw BumperException(
            when {
              e.status() == 401 -> Reason.Unauthorized
              e.status() <= 0 -> Reason.Unreachable(e.cause?.message ?: e.message.orEmpty())
              else -> Reason.Http(e.status())
            },
            e,
        )
      }

  private companion object {
    const val DEVICE_LIST = "GetGlobalDeviceList"
    val GSON = Gson()
  }
}

internal fun JsonObject.text(key: String): String =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString.orEmpty()

internal fun JsonObject.int(key: String): Int = intOrNull(key) ?: 0

internal fun JsonObject.intOrNull(key: String): Int? =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull()

internal fun JsonObject.flag(key: String): Boolean? = intOrNull(key)?.let { it == 1 }

internal fun JsonObject.obj(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject
