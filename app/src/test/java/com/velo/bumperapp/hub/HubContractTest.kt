package com.velo.bumperapp.hub

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.velo.bumperapp.bumper.BumperException
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.map.DraftZone
import com.velo.bumperapp.map.MapGrid
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.NoGoZone
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.Positions
import com.velo.bumperapp.map.Trace
import com.velo.bumperapp.map.TracePoint
import com.velo.bumperapp.map.Trail
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.CleanMode
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Consumable
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.model.Dnd
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Phone
import com.velo.bumperapp.model.Schedule
import com.velo.bumperapp.model.Suction
import com.velo.bumperapp.model.Totals
import com.velo.bumperapp.model.Water
import com.velo.bumperapp.push.AlertSnapshot
import com.velo.bumperapp.robot.ZonesFailure
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The app reads every `contract/` response example, and sends every request example. */
class HubContractTest {
  private val link = HubLink("https://hub.example.test", "token-for-tests")

  private fun robot(hub: FakeHub, id: String = FakeHub.ECOVACS): HubRobot {
    val device = HubClient(link, hub).robots().single { it.did == id }
    return HubRobot(HubClient(link, hub), device, Dispatchers.Unconfined)
  }

  private fun json(api: String, name: String) =
      JsonParser.parseString(FakeHub.example(api, name)).asJsonObject

  @Test
  fun givenEveryContractExample_whenListed_thenEachIsOneThisTestReadsOrSends() {
    fun listed(api: String) =
        Files.list(Path.of(System.getProperty("repo.root"), "contract", api, "v1")).use { files ->
          files.map { it.name.removeSuffix(".json") }.toList()
        }

    assertThat(listed("api"))
        .containsExactlyInAnyOrder(
            "hub",
            "robots",
            "status",
            "roidmi_status",
            "settings",
            "roidmi_settings",
            "settings_request",
            "roidmi_settings_request",
            "consumables",
            "map",
            "positions",
            "zones",
            "zones_request",
            "schedules",
            "schedules_request",
            "room_names",
            "room_name_request",
            "room_names_request",
            "clean_auto_request",
            "clean_rooms_request",
            "clean_area_request",
            "unauthorized",
            "alert",
            "trace",
            "roidmi_positions",
            "roidmi_trace",
        )
    assertThat(listed("lan")).containsExactlyInAnyOrder("pair_request", "pair_response", "phones")
  }

  @Test
  fun givenTheRoidmiStatusExample_whenRead_thenGivesActivityAndItsErrorCode() = runTest {
    val status = robot(FakeHub(), FakeHub.ROIDMI).status()

    assertThat(status.activity).isEqualTo(Activity.CLEANING)
    assertThat(status.cleanType).isEqualTo(Schedule.WHOLE_HOUSE)
    assertThat(status.errors).containsExactly(20)
  }

  @Test
  fun givenTheRobotsExample_whenListed_thenGivesKindAndCapabilities() {
    val underTest = HubClient(link, FakeHub())

    val robots = underTest.robots()

    assertThat(robots.first())
        .isEqualTo(
            Device(
                did = "did-1",
                cls = "",
                resource = "",
                serial = "",
                model = "model-1",
                nick = "Robot 1",
                online = true,
                kind = Device.ECOVACS,
                capabilities = Device.ECOVACS_CAPABILITIES,
            )
        )
    assertThat(robots.last().capabilities).isEmpty()
  }

  @Test
  fun givenAnyCall_whenSent_thenCarriesTheBearerToken() {
    val hub = FakeHub()

    HubClient(link, hub).robots()

    assertThat(hub.requests.single().headers()["Authorization"])
        .containsExactly("Bearer token-for-tests")
  }

  @Test
  fun givenTheHubExample_whenRead_thenGivesThePublicUrl() {
    assertThat(HubClient(link, FakeHub()).publicUrl()).isEqualTo("https://hub.example.test")
  }

  @Test
  fun givenTheStatusExample_whenRead_thenGivesActivityAndTheClean() = runTest {
    val underTest = robot(FakeHub())

    val status = underTest.status()

    assertThat(status.activity).isEqualTo(Activity.CLEANING)
    assertThat(status.battery).isEqualTo(64)
    assertThat(status.cleanType).isEqualTo(Schedule.ROOMS)
    assertThat(status.errors).containsExactly(102)
    assertThat(status.areaM2).isEqualTo(12)
    assertThat(status.seconds).isEqualTo(600)
  }

  @Test
  fun givenTheSettingsConsumablesAndSchedulesExamples_whenRead_thenGiveTheOverview() = runTest {
    val underTest = robot(FakeHub())

    val overview = underTest.overview()

    val settings = overview.settings
    assertThat(settings.suction).isEqualTo(Suction.QUIET)
    assertThat(settings.suctions).isEqualTo(Suction.ECOVACS)
    assertThat(settings.water).isEqualTo(Water.MEDIUM)
    assertThat(settings.mopAttached).isFalse()
    assertThat(settings.passes).isEqualTo(2)
    assertThat(settings.dnd).isEqualTo(Dnd(false, ClockTime(22, 0), ClockTime(8, 0)))
    assertThat(settings.volume).isEqualTo(5)
    assertThat(settings.volumeMax).isEqualTo(10)
    assertThat(settings.continuousCleaning).isTrue()
    assertThat(settings.trueDetect).isFalse()
    assertThat(settings.autoEmpty).isTrue()
    assertThat(settings.advancedMode).isNull()
    assertThat(settings.doubleClean).isNull()
    assertThat(overview.net?.ssid).isEqualTo("example-wifi")
    assertThat(overview.consumables)
        .containsExactly(
            Consumable(ConsumableType.SIDE_BRUSH, 100, 4000),
            Consumable(ConsumableType.FILTER, 3000, 4000),
        )
    assertThat(overview.totals).isEqualTo(Totals(512, 36000, 40))
    assertThat(overview.schedules)
        .containsExactly(
            Schedule(
                "17000000000010",
                true,
                "1111111",
                ClockTime(3, 15),
                Schedule.WHOLE_HOUSE,
                emptyList(),
                "mid-1",
            ),
            Schedule(
                "17000000000020",
                false,
                "1000001",
                ClockTime(9, 30),
                Schedule.ROOMS,
                listOf("5"),
                "mid-1",
            ),
        )
  }

  @Test
  fun givenTheRoidmiExamples_whenRead_thenGiveItsSettingsWithOffAndNoOtherReads() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub, FakeHub.ROIDMI)
    hub.requests.clear()

    val overview = underTest.overview()
    val map = underTest.map()

    assertThat(overview.settings.suction).isEqualTo(Suction.STANDARD)
    assertThat(overview.settings.suctions).contains(Suction.OFF)
    assertThat(overview.settings.mode).isEqualTo(CleanMode.SWEEP)
    assertThat(overview.settings.water).isEqualTo(Water.OFF)
    assertThat(overview.settings.waters).contains(Water.OFF)
    assertThat(overview.settings.dnd).isNull()
    assertThat(overview.settings.doubleClean).isFalse()
    assertThat(overview.schedules).isEmpty()
    assertThat(map).isNull()
    assertThat(hub.calls).containsExactly("GET /api/v1/robots/r-1/settings")
  }

  @Test
  fun givenTheMapExample_whenRead_thenCellsLandOnTheGridAndTheRoomKeepsItsCells() = runTest {
    val underTest = robot(FakeHub())

    val map = underTest.map()!!

    assertThat(map.mid).isEqualTo("mid-1")
    val origin = MapGrid.ORIGIN
    assertThat(map.grid[origin, origin]).isEqualTo(MapGrid.FLOOR)
    assertThat(map.grid[origin + 3, origin]).isEqualTo(MapGrid.WALL)
    assertThat(map.grid[origin + 2, origin + 2]).isEqualTo(MapGrid.CARPET)
    assertThat(map.grid[origin - 1, origin]).isEqualTo(MapGrid.EMPTY)
    val room = map.rooms.single()
    assertThat(room.mssid).isEqualTo("1")
    assertThat(room.name).isEqualTo("Room 1")
    assertThat(room.center).isEqualTo(PointMm(75, 75))
    assertThat(room.area).containsExactly(MmRect(0, 0, 150, 100), MmRect(0, 100, 100, 150))
    assertThat(room.contains(PointMm(75, 75))).isTrue()
    assertThat(room.contains(PointMm(125, 125))).isFalse()
    assertThat(map.zones.map { it.mssid }).containsExactly("0", "2")
    assertThat(map.zonesEtag).isEqualTo("mid-1:df52908f483aec86")
    assertThat(map.positions).isEqualTo(Positions(PointMm(10, 20), PointMm(0, 0)))
    assertThat(map.names).isEqualTo(mapOf("1" to "Room 1"))
  }

  @Test
  fun givenAMapWithCellsOfAnotherSize_whenRead_thenItIsABadResponse() = runTest {
    val map = json("api", "map").apply { addProperty("cell_mm", 25) }
    val underTest =
        robot(FakeHub { if (it.endsWith("/map")) Answer(200, map.toString()) else null })

    val failure = runCatching { underTest.map() }.exceptionOrNull()

    assertThat((failure as BumperException).reason).isInstanceOf(Reason.BadResponse::class.java)
  }

  @Test
  fun givenTheNoMapError_whenTheMapIsRead_thenThereIsNone() = runTest {
    val underTest =
        robot(FakeHub { if (it.endsWith("/map")) FakeHub.error(404, "no_map") else null })

    assertThat(underTest.map()).isNull()
  }

  @Test
  fun givenTheTraceExample_whenRead_thenGivesThePointsAndWhereThePathBreaks() = runTest {
    val trace = robot(FakeHub()).trace(Trail())

    assertThat(trace)
        .isEqualTo(
            Trace(
                "trace-1",
                0,
                listOf(
                    TracePoint(PointMm(100, 200), true),
                    TracePoint(PointMm(150, 200), true),
                    TracePoint(PointMm(400, 600), false),
                ),
            )
        )
  }

  @Test
  fun givenTheRoidmiPositionsAndTraceExamples_whenRead_thenTheRobotAndItsTrail() = runTest {
    val hub = FakeHub {
      if (it == "GET /api/v1/robots") Answer(200, FakeHub.robots("map", "trace")) else null
    }
    val underTest = robot(hub, FakeHub.ROIDMI)

    assertThat(underTest.positions("mid-1")).isEqualTo(Positions(PointMm(10, 20), PointMm(0, 0)))
    assertThat(underTest.trace(Trail()))
        .isEqualTo(
            Trace(
                "1700000100",
                0,
                listOf(
                    TracePoint(PointMm(100, 200), true),
                    TracePoint(PointMm(150, 200), true),
                    TracePoint(PointMm(150, 250), true),
                ),
            )
        )
  }

  @Test
  fun givenATrailAlreadyRead_whenTheTraceIsAsked_thenItAsksSinceItsEndAndForItsPath() = runTest {
    val hub = FakeHub()

    robot(hub).trace(Trail())
    robot(hub).trace(Trail("trace-1", List(3) { TracePoint(PointMm(it, 0), true) }))

    assertThat(
            hub.requests
                .map { URI(it.url()) }
                .filter { it.path.endsWith("/trace") }
                .map { it.rawQuery }
        )
        .containsExactly("since=0", "since=3&trace=trace-1")
  }

  @Test
  fun givenARobotWithoutATrace_whenAsked_thenNothingIsAskedOfTheHub() = runTest {
    val hub = FakeHub()

    assertThat(robot(hub, FakeHub.ROIDMI).trace(Trail())).isNull()
    assertThat(hub.calls.filter { it.endsWith("/trace") }).isEmpty()
  }

  @Test
  fun givenATraceWithABadPoint_whenRead_thenTheWholePageIsRefused() = runTest {
    for (point in listOf("[1,2]", "[1,2,1]", "[1,\"y\",true]", "{}")) {
      val hub = FakeHub {
        if (it.endsWith("/trace"))
            Answer(200, """{"trace":"t","start":0,"total":2,"points":[[0,0,true],$point]}""")
        else null
      }

      val failure = runCatching { robot(hub).trace(Trail()) }.exceptionOrNull()

      assertThat(failure).`as`(point).isInstanceOf(BumperException::class.java)
    }
  }

  @Test
  fun givenTheAlertExample_whenRead_thenGivesTheRobotMapPositionsAndWhenTheRobotWasThere() {
    val underTest = HubClient(link, FakeHub())

    val alert = HubJson.alert(underTest.call { alert("alert-1") })

    assertThat(alert)
        .isEqualTo(
            AlertSnapshot(
                "alert-1",
                "did-1",
                "mid-1",
                Positions(PointMm(10, 20), PointMm(0, 0)),
                robotAt = 1766316000,
            )
        )
  }

  @Test
  fun givenThePositionsAndZonesExamples_whenRead_thenGivePointsAndTheEtag() = runTest {
    val underTest = robot(FakeHub())

    val positions = underTest.positions("mid-1")
    val zones = underTest.zones("mid-1")

    assertThat(positions).isEqualTo(Positions(PointMm(10, 20), PointMm(0, 0)))
    assertThat(zones.etag).isEqualTo("mid-1:df52908f483aec86")
    assertThat(zones.zones.first())
        .isEqualTo(
            NoGoZone(
                "0",
                listOf(PointMm(0, 0), PointMm(0, 100), PointMm(100, 100), PointMm(100, 0)),
            )
        )
  }

  @Test
  fun givenEachCleanRequestExample_whenTheAppCleans_thenItSendsExactlyThatBody() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)

    underTest.cleanAll()
    underTest.cleanRooms(listOf("6", "1"))
    underTest.cleanZone(PointMm(100, 200), PointMm(-300, 600))

    assertThat(hub.bodies("POST /api/v1/robots/did-1/clean"))
        .containsExactly(
            json("api", "clean_auto_request"),
            json("api", "clean_rooms_request"),
            json("api", "clean_area_request"),
        )
  }

  @Test
  fun givenTheControls_whenSent_thenEachPostsItsPath() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)
    hub.requests.clear()

    underTest.pause()
    underTest.resume()
    underTest.stop()
    underTest.returnToDock()
    underTest.locate()

    assertThat(hub.calls)
        .containsExactly(
            "POST /api/v1/robots/did-1/pause",
            "POST /api/v1/robots/did-1/resume",
            "POST /api/v1/robots/did-1/stop",
            "POST /api/v1/robots/did-1/dock",
            "POST /api/v1/robots/did-1/locate",
        )
  }

  @Test
  fun givenTheSettingsRequestExample_whenEachSettingIsSet_thenTheirPatchesMakeIt() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)

    underTest.setSuction(Suction.MAX)
    underTest.setDnd(Dnd(true, ClockTime(22, 0), ClockTime(8, 5)))
    underTest.setAutoEmpty(false)

    val sent = hub.bodies("PATCH /api/v1/robots/did-1/settings")
    assertThat(sent).hasSize(3).allSatisfy { assertThat(it.size()).isEqualTo(1) }
    val merged =
        sent.fold(JsonObject()) { all, one ->
          all.also { one.entrySet().forEach { (k, v) -> all.add(k, v) } }
        }
    assertThat(merged).isEqualTo(json("api", "settings_request"))
  }

  @Test
  fun givenTheRoidmiSettingsRequestExample_whenEachSettingIsSet_thenTheirPatchesMakeIt() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub, FakeHub.ROIDMI)

    underTest.setSuction(Suction.MAX_PLUS)
    underTest.setMode(CleanMode.SWEEP_AND_MOP)
    underTest.setWater(Water.HIGH)
    underTest.setDoubleClean(true)

    val merged = JsonObject()
    hub.bodies("PATCH /api/v1/robots/r-1/settings").forEach { one ->
      one.entrySet().forEach { (k, v) -> merged.add(k, v) }
    }
    assertThat(merged).isEqualTo(json("api", "roidmi_settings_request"))
  }

  @Test
  fun givenTheSchedulesRequestExample_whenBuilt_thenTheAppSendsExactlyThatBody() {
    val first =
        Schedule(
            "17000000000010",
            false,
            "1111111",
            ClockTime(3, 15),
            Schedule.WHOLE_HOUSE,
            emptyList(),
            "mid-1",
        )
    val added =
        Schedule("", true, "0111110", ClockTime(8, 0), Schedule.ROOMS, listOf("5", "7"), "mid-1")

    val underTest = HubJson.schedulesRequest("37eb918a5bdd9025", listOf(first, added))

    assertThat(underTest).isEqualTo(json("api", "schedules_request"))
  }

  @Test
  fun givenReadSchedules_whenOneIsSwitchedOff_thenTheWholeListGoesWithTheReadEtag() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)
    val listed = underTest.overview().schedules

    underTest.editSchedule(listed.first(), listed.first().copy(enabled = false))

    val sent = hub.bodies("PUT /api/v1/robots/did-1/schedules").single()
    assertThat(sent["etag"].asString).isEqualTo("37eb918a5bdd9025")
    val schedules = sent.getAsJsonArray("schedules")
    assertThat(schedules.map { it.asJsonObject["id"].asString })
        .containsExactly("17000000000010", "17000000000020")
    assertThat(schedules[0].asJsonObject["enabled"].asBoolean).isFalse()
    assertThat(schedules[1]).isEqualTo(json("api", "schedules").getAsJsonArray("schedules")[1])
  }

  @Test
  fun givenSchedulesChangedElsewhere_whenTheWriteIsRefused_thenTheNextWriteReadsThemAgain() =
      runTest {
        var refused = true
        val hub = FakeHub {
          if (refused && it.startsWith("PUT")) FakeHub.error(409, "changed", "schedules_changed")
          else null
        }
        val underTest = robot(hub)
        val listed = underTest.overview().schedules
        val failure = runCatching { underTest.deleteSchedule(listed.first().sid) }.exceptionOrNull()
        refused = false

        underTest.deleteSchedule(listed.first().sid)

        assertThat((failure as BumperException).reason)
            .isEqualTo(Reason.Changed("schedules_changed"))
        assertThat(hub.calls.filter { it.endsWith("/schedules") })
            .containsExactly(
                "GET /api/v1/robots/did-1/schedules",
                "PUT /api/v1/robots/did-1/schedules",
                "GET /api/v1/robots/did-1/schedules",
                "PUT /api/v1/robots/did-1/schedules",
            )
      }

  @Test
  fun givenAScheduleOfAnotherMode_whenSentBack_thenItKeepsThatMode() {
    val other =
        json("api", "schedules").apply {
          getAsJsonArray("schedules")[0].asJsonObject.addProperty("mode", "other")
        }

    val underTest = HubJson.schedule(HubJson.schedules(other).first())

    assertThat(underTest["mode"].asString).isEqualTo("other")
  }

  @Test
  fun givenAScheduleTheHubNoLongerLists_whenEdited_thenItIsGone() = runTest {
    val underTest = robot(FakeHub())
    val gone = Schedule("17000000000099", true, "1111111", ClockTime(1, 0), Schedule.WHOLE_HOUSE)

    val failure = runCatching { underTest.editSchedule(gone, gone) }.exceptionOrNull()

    assertThat((failure as BumperException).reason).isEqualTo(Reason.ScheduleGone)
  }

  @Test
  fun givenTheZonesRequestExample_whenADraftIsSaved_thenTheAppSendsExactlyThatBody() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)
    val read = underTest.zones("mid-1")
    val base = ZoneDraft.of("mid-1", read.zones, MmRect(-5000, -5000, 5000, 5000), read.etag)
    val draft =
        base.copy(
            zones =
                listOf(
                    DraftZone(0, "0", read.zones[0].polygon, MmRect(0, 0, 300, 300)),
                    DraftZone(2, null, emptyList(), MmRect(400, 0, 700, 300)),
                ),
            removed = listOf(base.zones[1]),
        )

    val failure = underTest.saveZones(draft)

    assertThat(failure).isNull()
    assertThat(hub.bodies("PUT /api/v1/robots/did-1/zones").single())
        .isEqualTo(json("api", "zones_request"))
  }

  @Test
  fun givenAnUnchangedZone_whenSaved_thenItGoesWithItsPolygonAsRead() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)
    val read = underTest.zones("mid-1")
    val draft = ZoneDraft.of("mid-1", read.zones, MmRect(-5000, -5000, 5000, 5000), read.etag)

    underTest.saveZones(draft.deleted(0))

    val sent = hub.bodies("PUT /api/v1/robots/did-1/zones").single().getAsJsonArray("zones")
    assertThat(sent.single())
        .isEqualTo(
            json("api", "zones").getAsJsonArray("zones")[1].asJsonObject.apply {
              remove("editable")
            }
        )
  }

  @Test
  fun givenEachZoneError_whenSaving_thenItSaysWhyNothingOrNotAllWasSaved() = runTest {
    suspend fun failure(answer: Answer): ZonesFailure? {
      val underTest = robot(FakeHub { if (it.startsWith("PUT")) answer else null })
      return underTest.saveZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), "mid-1:x"))
    }

    assertThat(failure(FakeHub.error(409, "changed", "map_changed")))
        .isEqualTo(ZonesFailure.MAP_CHANGED)
    assertThat(failure(FakeHub.error(409, "changed", "zones_changed")))
        .isEqualTo(ZonesFailure.ZONES_CHANGED)
    assertThat(failure(FakeHub.error(409, "refused", "zone_not_stored")))
        .isEqualTo(ZonesFailure.NOT_STORED)
    assertThat(failure(FakeHub.error(502, "unreachable", "zones_unknown")))
        .isEqualTo(ZonesFailure.UNKNOWN)
  }

  @Test
  fun givenTheRoomNameRequestExample_whenARoomIsRenamed_thenTheAppSendsExactlyThatBody() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)

    underTest.renameRoom("mid-1", "1", " Room 1 ")

    assertThat(hub.bodies("PUT /api/v1/robots/did-1/rooms/1").single())
        .isEqualTo(json("api", "room_name_request"))
  }

  @Test
  fun givenTheRoomNamesRequestExample_whenKeptNamesAreSent_thenTheAppSendsExactlyThatBody() {
    val hub = FakeHub()

    HubClient(link, hub).roomNames("did-1", "mid-1", mapOf("1" to "Room 1", "2" to "Room 2"))

    assertThat(hub.bodies("POST /api/v1/robots/did-1/room-names").single())
        .isEqualTo(json("api", "room_names_request"))
  }

  @Test
  fun givenAConsumable_whenReset_thenItPostsItsName() = runTest {
    val hub = FakeHub()
    val underTest = robot(hub)
    hub.requests.clear()

    underTest.resetConsumable(ConsumableType.SIDE_BRUSH)

    assertThat(hub.calls).containsExactly("POST /api/v1/robots/did-1/consumables/side_brush/reset")
  }

  @Test
  fun givenEachHubError_whenACallFails_thenItHasItsReason() {
    fun reason(answer: Answer): Reason =
        (runCatching { HubClient(link, FakeHub { answer }).robots() }.exceptionOrNull()
                as BumperException)
            .reason

    assertThat(reason(Answer(401, FakeHub.example("api", "unauthorized"))))
        .isEqualTo(Reason.Unauthorized)
    assertThat(reason(FakeHub.error(503, "busy"))).isEqualTo(Reason.Busy)
    assertThat(reason(FakeHub.error(404, "unsupported"))).isEqualTo(Reason.Unsupported)
    assertThat(reason(FakeHub.error(502, "unreachable", "no answer")))
        .isEqualTo(Reason.Unreachable("no answer"))
    assertThat(reason(FakeHub.error(409, "refused", "no_map"))).isEqualTo(Reason.NoMap)
    assertThat(reason(FakeHub.error(409, "refused", "nope"))).isEqualTo(Reason.Robot("", "nope"))
    assertThat(reason(FakeHub.error(409, "changed", "schedules_changed")))
        .isEqualTo(Reason.Changed("schedules_changed"))
    assertThat(reason(FakeHub.error(404, "unknown_robot"))).isEqualTo(Reason.Http(404))
  }

  @Test
  fun givenA401WithoutTheHubsBody_whenACallFails_thenItIsNotTakenAsARevokedToken() {
    fun reason(answer: Answer): Reason =
        (runCatching { HubClient(link, FakeHub { answer }).robots() }.exceptionOrNull()
                as BumperException)
            .reason

    assertThat(reason(Answer(401, "", mapOf("WWW-Authenticate" to "Basic realm=\"x\""))))
        .isEqualTo(Reason.Http(401))
    assertThat(reason(Answer(401, "<html>401</html>"))).isEqualTo(Reason.Http(401))
    assertThat(reason(Answer(401, """{"error":"denied"}"""))).isEqualTo(Reason.Http(401))
    assertThat(reason(Answer(403, """{"error":"unauthorized"}"""))).isEqualTo(Reason.Http(403))
  }

  @Test
  fun givenAnyLan401_whenPairing_thenItIsABadLogin() {
    val underTest =
        LanClient(LanLogin("https://lan.example.test", "u", "p"), FakeHub { Answer(401, "") })

    val failure = runCatching { underTest.pair("Phone 1") }.exceptionOrNull()

    assertThat((failure as BumperException).reason).isEqualTo(Reason.BadLogin)
  }

  @Test
  fun givenTheMapExample_whenTheCurrentMapIsAsked_thenItIsItsMid() {
    assertThat(HubClient(link, FakeHub()).currentMap(FakeHub.ECOVACS)).isEqualTo("mid-1")
    val noMap = FakeHub { if (it.endsWith("/map")) FakeHub.error(404, "no_map") else null }
    assertThat(HubClient(link, noMap).currentMap(FakeHub.ECOVACS)).isNull()
  }

  private class ScheduleHub {
    var etag = "37eb918a5bdd9025"
    var writes = 0
    val hub: FakeHub = FakeHub { call ->
      if (call != "PUT /api/v1/robots/did-1/schedules") return@FakeHub null
      val sent = JsonParser.parseString(String(hub.requests.last().body())).asJsonObject
      if (sent["etag"].asString != etag) {
        return@FakeHub FakeHub.error(409, "changed", "schedules_changed")
      }
      etag = "e${++writes}"
      Answer(200, sent.apply { addProperty("etag", etag) }.toString())
    }
  }

  @Test
  fun givenTwoQuickScheduleToggles_whenBothRun_thenTheSecondWaitsAndUsesTheFirstsEtag() = runTest {
    val fake = ScheduleHub()
    val device = HubClient(link, fake.hub).robots().first()
    val underTest =
        HubRobot(HubClient(link, fake.hub), device, StandardTestDispatcher(testScheduler))
    val listed = underTest.overview().schedules

    val first = async { underTest.editSchedule(listed[0], listed[0].copy(enabled = false)) }
    val second = async { underTest.editSchedule(listed[1], listed[1].copy(enabled = true)) }
    first.await()
    second.await()

    assertThat(fake.writes).isEqualTo(2)
  }

  @Test
  fun givenAnOverviewReadBeforeAWrite_whenItLandsAfter_thenItsOldEtagIsNotKept() = runTest {
    val fake = ScheduleHub()
    val device = HubClient(link, fake.hub).robots().first()
    val underTest =
        HubRobot(HubClient(link, fake.hub), device, StandardTestDispatcher(testScheduler))
    val listed = underTest.overview().schedules

    val stale = async { underTest.overview() }
    val write = async { underTest.editSchedule(listed[0], listed[0].copy(enabled = false)) }
    stale.await()
    write.await()
    underTest.editSchedule(listed[1], listed[1].copy(enabled = true))

    assertThat(fake.writes).isEqualTo(2)
  }

  @Test
  fun givenThePairRequestExample_whenPairing_thenTheAppSendsItWithBasicAuth() {
    val hub = FakeHub()
    val underTest = LanClient(LanLogin("https://lan.example.test:30843", "user", "secret"), hub)

    val pairing = underTest.pair("Phone 1")

    assertThat(hub.bodies("POST /lan/v1/pair").single()).isEqualTo(json("lan", "pair_request"))
    assertThat(hub.requests.single().headers()["Authorization"].orEmpty().single())
        .startsWith("Basic ")
    assertThat(pairing)
        .isEqualTo(
            Pairing(
                "dG9rZW4tZm9yLXRlc3RzLW9ubHktbm90LWEtc2VjcmV0",
                "0123456789abcdef",
                "https://hub.example.test",
            )
        )
    assertThat(pairing.toString()).doesNotContain(pairing.token)
  }

  @Test
  fun givenThePhonesExample_whenListed_thenGivesEachPhone() {
    val hub = FakeHub()
    val underTest = LanClient(LanLogin("https://lan.example.test:30843", "user", "secret"), hub)

    assertThat(underTest.phones())
        .containsExactly(Phone("0123456789abcdef", "Phone 1", 1766316000, 1766319600))
    underTest.revoke("0123456789abcdef")
    assertThat(hub.calls.last()).isEqualTo("DELETE /lan/v1/phones/0123456789abcdef")
  }

  @Test
  fun givenAWrongPasswordOrTooManyTries_whenPairing_thenItSaysSoAndNotUnauthorized() {
    fun reason(answer: Answer) =
        (runCatching {
              LanClient(LanLogin("https://lan.example.test", "u", "p"), FakeHub { answer })
                  .pair("Phone 1")
            }
                .exceptionOrNull() as BumperException)
            .reason

    assertThat(reason(Answer(401, """{"error":"unauthorized"}"""))).isEqualTo(Reason.BadLogin)
    assertThat(reason(Answer(429, """{"error":"too_many"}""", mapOf("Retry-After" to "30"))))
        .isEqualTo(Reason.Throttled(30))
  }
}
