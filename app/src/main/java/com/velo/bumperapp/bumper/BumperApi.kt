package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import feign.Headers
import feign.RequestLine

/** The two Bumper endpoints the app calls. */
interface BumperApi {
  @RequestLine("POST /api/appsvr/app.do")
  @Headers("Content-Type: application/json")
  fun appSvr(request: AppRequest): JsonObject?

  @RequestLine("POST /api/iot/devmanager.do")
  @Headers("Content-Type: application/json")
  fun devManager(request: CommandRequest): JsonObject?
}

/** A call to the app server, such as `GetGlobalDeviceList`. */
data class AppRequest(val todo: String)

/** A command forwarded to a robot; `toId` is the device id, never the serial. */
data class CommandRequest(
    val cmdName: String,
    val payload: Payload,
    val toId: String,
    val toRes: String,
    val toType: String,
    val payloadType: String = "j",
    val td: String = "q",
)

/** The command payload. */
data class Payload(val header: Header, val body: Body)

/** The command header; `tzm` is the phone's UTC offset in minutes. */
data class Header(val ts: String, val tzm: Int, val pri: String = "1", val ver: String = "0.0.50")

/** The command arguments. */
data class Body(val data: Any)
