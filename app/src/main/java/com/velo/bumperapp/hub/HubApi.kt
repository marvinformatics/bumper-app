package com.velo.bumperapp.hub

import com.google.gson.JsonObject
import feign.Headers
import feign.Param
import feign.RequestLine

/** The hub's public API, `/api/v1/`; every call carries the phone's token. */
interface HubApi {
  @RequestLine("GET /api/v1/hub") fun hub(): JsonObject?

  @RequestLine("GET /api/v1/robots") fun robots(): JsonObject?

  @RequestLine("GET /api/v1/alerts/{id}") fun alert(@Param("id") id: String): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/status") fun status(@Param("id") id: String): JsonObject?

  @RequestLine("POST /api/v1/robots/{id}/clean")
  @Headers("Content-Type: application/json")
  fun clean(@Param("id") id: String, request: JsonObject): JsonObject?

  @RequestLine("POST /api/v1/robots/{id}/{action}")
  fun control(@Param("id") id: String, @Param("action") action: String): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/settings")
  fun settings(@Param("id") id: String): JsonObject?

  @RequestLine("PATCH /api/v1/robots/{id}/settings")
  @Headers("Content-Type: application/json")
  fun patchSettings(@Param("id") id: String, request: JsonObject): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/consumables")
  fun consumables(@Param("id") id: String): JsonObject?

  @RequestLine("POST /api/v1/robots/{id}/consumables/{name}/reset")
  fun resetConsumable(@Param("id") id: String, @Param("name") name: String): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/map") fun map(@Param("id") id: String): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/positions")
  fun positions(@Param("id") id: String): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/trace?since={since}&trace={trace}")
  fun trace(
      @Param("id") id: String,
      @Param("since") since: Int,
      @Param("trace") trace: String?,
  ): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/zones") fun zones(@Param("id") id: String): JsonObject?

  @RequestLine("PUT /api/v1/robots/{id}/zones")
  @Headers("Content-Type: application/json")
  fun putZones(@Param("id") id: String, request: JsonObject): JsonObject?

  @RequestLine("GET /api/v1/robots/{id}/schedules")
  fun schedules(@Param("id") id: String): JsonObject?

  @RequestLine("PUT /api/v1/robots/{id}/schedules")
  @Headers("Content-Type: application/json")
  fun putSchedules(@Param("id") id: String, request: JsonObject): JsonObject?

  @RequestLine("PUT /api/v1/robots/{id}/rooms/{room}")
  @Headers("Content-Type: application/json")
  fun nameRoom(
      @Param("id") id: String,
      @Param("room") room: String,
      request: JsonObject,
  ): JsonObject?

  @RequestLine("POST /api/v1/robots/{id}/room-names")
  @Headers("Content-Type: application/json")
  fun uploadRoomNames(@Param("id") id: String, request: JsonObject): JsonObject?
}

/** The hub's LAN API, `/lan/v1/`: pairing and the paired phones, with the username and password. */
interface LanApi {
  @RequestLine("POST /lan/v1/pair")
  @Headers("Content-Type: application/json")
  fun pair(request: JsonObject): JsonObject?

  @RequestLine("GET /lan/v1/phones") fun phones(): JsonObject?

  @RequestLine("DELETE /lan/v1/phones/{id}") fun revoke(@Param("id") id: String)
}
