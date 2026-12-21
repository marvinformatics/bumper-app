package com.velo.bumperapp.bumper

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Water
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ResponsesTest {
  private fun json(text: String): JsonObject = JsonParser.parseString(text).asJsonObject

  private val docked = json("""{"isCharging":1,"mode":"slot"}""")
  private val full = json("""{"value":100,"isLow":0}""")
  private val noError = json("""{"code":[0]}""")
  private val stats = json("""{"area":12,"time":600,"type":"auto"}""")

  @Test
  fun givenIdleOnTheDockAtFullBattery_whenMapped_thenDocked() {
    val underTest =
        Responses.status(
            json("""{"trigger":"workComplete","state":"idle"}"""),
            docked,
            full,
            noError,
            stats,
        )

    assertThat(underTest.activity).isEqualTo(Activity.DOCKED)
    assertThat(underTest.battery).isEqualTo(100)
    assertThat(underTest.errors).isEmpty()
    assertThat(underTest.areaM2).isNull()
  }

  @Test
  fun givenIdleOnTheDockBelowFullBattery_whenMapped_thenCharging() {
    val underTest =
        Responses.status(
            json("""{"state":"idle"}"""),
            docked,
            json("""{"value":64}"""),
            noError,
            null,
        )

    assertThat(underTest.activity).isEqualTo(Activity.CHARGING)
    assertThat(underTest.battery).isEqualTo(64)
  }

  @Test
  fun givenIdleOffTheDock_whenMapped_thenIdle() {
    val underTest =
        Responses.status(
            json("""{"state":"idle"}"""),
            json("""{"isCharging":0}"""),
            full,
            null,
            null,
        )

    assertThat(underTest.activity).isEqualTo(Activity.IDLE)
  }

  @Test
  fun givenCleaningWorking_whenMapped_thenCleaningWithAreaAndTime() {
    val clean =
        json(
            """{"state":"clean","cleanState":{"motionState":"working","content":{"type":"spotArea"}}}"""
        )

    val underTest = Responses.status(clean, json("""{"isCharging":0}"""), full, noError, stats)

    assertThat(underTest.activity).isEqualTo(Activity.CLEANING)
    assertThat(underTest.cleanType).isEqualTo("spotArea")
    assertThat(underTest.areaM2).isEqualTo(12)
    assertThat(underTest.seconds).isEqualTo(600)
  }

  @Test
  fun givenCleaningPaused_whenMapped_thenPaused() {
    val clean =
        json("""{"state":"clean","cleanState":{"motionState":"pause","content":{"type":"auto"}}}""")

    assertThat(Responses.status(clean, null, null, null, null).activity).isEqualTo(Activity.PAUSED)
  }

  @Test
  fun givenGoingToCharge_whenMapped_thenReturning() {
    val underTest = Responses.status(json("""{"state":"goCharging"}"""), null, full, null, null)

    assertThat(underTest.activity).isEqualTo(Activity.RETURNING)
  }

  @Test
  fun givenErrorCodes_whenMapped_thenKeepsAllButZero() {
    val underTest =
        Responses.status(
            json("""{"state":"idle"}"""),
            null,
            null,
            json("""{"code":[0,102,110]}"""),
            null,
        )

    assertThat(underTest.errors).containsExactly(102, 110)
  }

  @Test
  fun givenDeviceList_whenMapped_thenUsesTheDeviceIdNotTheSerial() {
    val list =
        json(
            """{"devices":[{"did":"did-1","class":"cls-1","resource":"res-1","name":"SERIAL1",
              "deviceName":"Some Robot","nick":"","status":1}]}"""
        )

    val underTest = Responses.devices(list).single()

    assertThat(underTest.did).isEqualTo("did-1")
    assertThat(underTest.serial).isEqualTo("SERIAL1")
    assertThat(underTest.label).isEqualTo("Some Robot")
    assertThat(underTest.online).isTrue()
  }

  @Test
  fun givenSettingsResponses_whenMapped_thenEveryFieldIsRead() {
    val underTest =
        Responses.settings(
            speed = json("""{"speed":1000}"""),
            water = json("""{"enable":0,"amount":2}"""),
            cleanCount = json("""{"count":2}"""),
            block = json("""{"enable":0,"start":"22:0","end":"8:0"}"""),
            volume = json("""{"total":10,"volume":5}"""),
            breakPoint = json("""{"enable":1}"""),
            advancedMode = null,
            trueDetect = json("""{"enable":0}"""),
            autoEmpty = json("""{"status":0,"enable":1}"""),
        )

    assertThat(underTest.suction).isEqualTo(Suction.QUIET)
    assertThat(underTest.water).isEqualTo(Water.MEDIUM)
    assertThat(underTest.mopAttached).isFalse()
    assertThat(underTest.passes).isEqualTo(2)
    assertThat(underTest.dnd?.start).isEqualTo(ClockTime(22, 0))
    assertThat(underTest.dnd?.end?.robot).isEqualTo("8:0")
    assertThat(underTest.volume).isEqualTo(5)
    assertThat(underTest.continuousCleaning).isTrue()
    assertThat(underTest.advancedMode).isNull()
    assertThat(underTest.trueDetect).isFalse()
    assertThat(underTest.autoEmpty).isTrue()
  }

  @Test
  fun givenLifeSpans_whenMapped_thenGivesPercentLeft() {
    val life =
        JsonParser.parseString(
            """[{"type":"sideBrush","left":100,"total":4000},{"type":"heap","left":3000,"total":4000}]"""
        )

    val underTest = Responses.consumables(life)

    assertThat(underTest.map { it.type to it.percent })
        .containsExactly(ConsumableType.SIDE_BRUSH to 2, ConsumableType.FILTER to 75)
  }

  @Test
  fun givenSchedule_whenMapped_thenReadsTheCleanTypeFromTheNestedJson() {
    val sched =
        JsonParser.parseString(
            """[{"enable":1,"repeat":"0101010","hour":9,"minute":30,
              "content":{"name":"clean","jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}]"""
        )

    val underTest = Responses.schedules(sched).single()

    assertThat(underTest.time).isEqualTo(ClockTime(9, 30))
    assertThat(underTest.repeat).isEqualTo("0101010")
    assertThat(underTest.type).isEqualTo("auto")
    assertThat(underTest.enabled).isTrue()
  }

  @Test
  fun givenARoomSchedule_whenMapped_thenReadsItsSidAndRooms() {
    val sched =
        JsonParser.parseString(
            """[{"enable":0,"sid":"17000000000010","repeat":"1000001","hour":3,"minute":15,
              "content":{"name":"clean","jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"spotArea\",\"value\":\"5,7\"}}"}}]"""
        )

    val underTest = Responses.schedules(sched).single()

    assertThat(underTest.sid).isEqualTo("17000000000010")
    assertThat(underTest.type).isEqualTo("spotArea")
    assertThat(underTest.rooms).containsExactly("5", "7")
    assertThat(underTest.enabled).isFalse()
  }

  @Test
  fun givenRobotPositionInvalid_whenMapped_thenOnlyTheDockIsKnown() {
    val pos =
        json(
            """{"deebotPos":{"x":5,"y":6,"a":-37,"invalid":1},
              "chargePos":[{"x":-100,"y":250,"a":0,"t":1,"invalid":0}]}"""
        )

    val underTest = Responses.positions(pos)

    assertThat(underTest.robot).isNull()
    assertThat(underTest.dock).isEqualTo(PointMm(-100, 250))
  }
}
