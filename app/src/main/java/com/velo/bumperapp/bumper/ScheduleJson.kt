package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.velo.bumperapp.model.Schedule

/**
 * The plan a schedule stores in `content.jsonStr`, shaped as the robot stores it:
 * `{"router":"plan", "content":{"type":"auto"}}`, or for rooms
 * `{"router":"plan","content":{"type":"spotArea","value":"1,3","subtype":"0","areaName":""}}`.
 */
object ScheduleJson {
  /**
   * `existing` with its clean type and rooms replaced by those of `schedule`; every other key stays
   * as the robot wrote it, and a room plan gets `subtype` and `areaName` when it has none.
   */
  fun plan(existing: JsonObject?, schedule: Schedule): JsonObject {
    val plan = existing?.deepCopy() ?: JsonObject().apply { addProperty("router", "plan") }
    val content = plan.obj("content") ?: JsonObject().also { plan.add("content", it) }
    content.addProperty("type", schedule.type)
    if (schedule.wholeHouse) {
      ROOM_KEYS.forEach(content::remove)
    } else {
      content.addProperty("value", schedule.rooms.joinToString(","))
      if (!content.has("subtype")) content.addProperty("subtype", "0")
      if (!content.has("areaName")) content.addProperty("areaName", "")
    }
    return plan
  }

  private val ROOM_KEYS = listOf("value", "subtype", "areaName")
}
