package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.velo.bumperapp.model.Schedule

/** The plan a schedule stores in `content.jsonStr`, e.g. `{"router":"plan","content":{...}}`. */
object ScheduleJson {
  /**
   * `existing` with its clean type and rooms replaced by those of `schedule`; every other key, such
   * as `router` or `subtype`, stays as the robot wrote it.
   */
  fun plan(existing: JsonObject?, schedule: Schedule): JsonObject {
    val plan = existing?.deepCopy() ?: JsonObject().apply { addProperty("router", "plan") }
    val content = plan.obj("content") ?: JsonObject().also { plan.add("content", it) }
    content.addProperty("type", schedule.type)
    if (schedule.wholeHouse) content.remove("value")
    else content.addProperty("value", schedule.rooms.joinToString(","))
    return plan
  }
}
