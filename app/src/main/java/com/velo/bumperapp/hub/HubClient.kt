package com.velo.bumperapp.hub

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.push.AlertSnapshot
import feign.Client
import feign.Feign
import feign.FeignException
import feign.Request
import feign.RetryableException
import feign.Retryer
import feign.auth.BasicAuthRequestInterceptor
import feign.codec.DecodeException
import feign.gson.GsonDecoder
import feign.gson.GsonEncoder
import java.util.concurrent.TimeUnit

/** Talks to a paired hub's public API. Calls block; a failure is a [BumperException]. */
class HubClient(val link: HubLink, client: Client? = null) {
  val api: HubApi =
      builder(client)
          .requestInterceptor { it.header("Authorization", "Bearer ${link.token}") }
          .target(HubApi::class.java, link.url.trimEnd('/'))

  fun publicUrl(): String =
      call { hub() }.string("public_url") ?: throw bad("the hub sent no public_url")

  fun robots(): List<Device> = HubJson.robots(call { api.robots() })

  fun call(block: HubApi.() -> JsonObject?): JsonObject = Hub.call { api.block() }

  fun alert(id: String): AlertSnapshot = HubJson.alert(call { alert(id) })

  fun currentMap(robot: String): String? =
      try {
        call { map(robot) }.string("map")
      } catch (e: BumperException) {
        if (e.reason == Reason.NoMap) null else throw e
      }

  fun roomNames(robot: String, mid: String, names: Map<String, String>) {
    call { uploadRoomNames(robot, HubJson.roomNames(mid, names)) }
  }

  companion object {
    internal fun builder(client: Client?): Feign.Builder =
        Feign.builder()
            .apply { if (client != null) client(client) }
            .encoder(GsonEncoder(Hub.GSON))
            .decoder(GsonDecoder(Hub.GSON))
            .retryer(Retryer.NEVER_RETRY)
            .options(Request.Options(10, TimeUnit.SECONDS, 40, TimeUnit.SECONDS, true))
  }
}

/** The pairing that a LAN call gives: the token, this phone's id and the hub's public URL. */
data class Pairing(val token: String, val phoneId: String, val publicUrl: String) {
  override fun toString() = "Pairing(token=***, phoneId=$phoneId, publicUrl=$publicUrl)"
}

/** Talks to the hub's LAN listener with the username and password: pairs and manages phones. */
class LanClient(login: LanLogin, client: Client? = null) {
  private val api: LanApi =
      HubClient.builder(client)
          .requestInterceptor(
              BasicAuthRequestInterceptor(login.user, login.password, Charsets.UTF_8)
          )
          .target(LanApi::class.java, login.url.trimEnd('/'))

  private fun call(block: () -> JsonObject?): JsonObject =
      try {
        Hub.call(block)
      } catch (e: BumperException) {
        val refused = e.reason == Reason.Unauthorized || e.reason == Reason.Http(401)
        if (refused) throw BumperException(Reason.BadLogin, e) else throw e
      }

  fun pair(phone: String): Pairing {
    val answer = call { api.pair(JsonObject().apply { addProperty("phone", phone) }) }
    return Pairing(
        answer.string("token") ?: throw bad("the hub sent no token"),
        answer.string("phone_id") ?: throw bad("the hub sent no phone id"),
        answer.string("public_url") ?: throw bad("the hub sent no public_url"),
    )
  }

  fun phones(): List<Phone> = HubJson.phones(call { api.phones() })

  fun revoke(id: String) {
    call {
      api.revoke(id)
      JsonObject()
    }
  }
}

private fun bad(detail: String) = BumperException(Reason.BadResponse(detail))

internal object Hub {
  val GSON = Gson()

  fun call(block: () -> JsonObject?): JsonObject =
      try {
        block() ?: throw bad("empty body")
      } catch (e: DecodeException) {
        throw BumperException(Reason.BadResponse(e.message.orEmpty()), e)
      } catch (e: FeignException) {
        throw BumperException(reason(e), e)
      }

  private fun reason(e: FeignException): Reason {
    val status = e.status()
    if (status <= 0) return Reason.Unreachable(e.cause?.message ?: e.message.orEmpty())
    if (status == 429) return Reason.Throttled(retryAfter(e))
    val body =
        try {
          JsonParser.parseString(e.contentUTF8()).takeIf { it.isJsonObject }?.asJsonObject
        } catch (_: RuntimeException) {
          null
        }
    val detail = body?.string("detail").orEmpty()
    return when (body?.string("error")) {
      "unauthorized" -> if (status == 401) Reason.Unauthorized else Reason.Http(status)
      "unreachable" -> Reason.Unreachable(detail)
      "refused" -> if (detail == "no_map") Reason.NoMap else Reason.Robot("", detail)
      "changed" -> Reason.Changed(detail)
      "busy" -> Reason.Busy
      "unsupported" -> Reason.Unsupported
      "no_map" -> Reason.NoMap
      else -> Reason.Http(status)
    }
  }

  private fun retryAfter(e: FeignException): Int {
    val retryAtEpochMillis = (e as? RetryableException)?.retryAfter() ?: return 0
    return ((retryAtEpochMillis - System.currentTimeMillis() + 999) / 1000).coerceAtLeast(0).toInt()
  }
}
