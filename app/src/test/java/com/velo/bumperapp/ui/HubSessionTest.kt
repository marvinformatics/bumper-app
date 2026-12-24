package com.velo.bumperapp.ui

import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.map.MmRect
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.ConsumableType
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.store.TokenUnreadable
import java.net.URI
import java.security.KeyStoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The session's journeys through a fake hub serving the contract examples. */
@OptIn(ExperimentalCoroutinesApi::class)
class HubSessionTest {
  private val login = LanLogin("https://lan.example.test:30843", "user", "secret")
  private val paired = HubLink("https://hub.example.test", "token-for-tests")

  private fun TestScope.session(
      scope: CoroutineScope,
      store: MemoryStore,
      hub: FakeHub,
      render: suspend (RobotMap) -> MapUi? = { null },
  ): Session {
    val io = StandardTestDispatcher(testScheduler)
    return Session(
        scope,
        io,
        store,
        Network(store, hub = hub, lan = hub, io = io, compute = io),
        render,
    )
  }

  @Test
  fun givenTheLanLogin_whenPaired_thenTheTokenIsKeptAndTheRobotsListed() = runTest {
    val store = MemoryStore(server = Server("http://bumper.test"), deviceId = "did-9")
    val underTest = session(backgroundScope, store, FakeHub())

    underTest.pair(login, "Phone 1")
    runCurrent()

    assertThat(store.hub)
        .isEqualTo(
            HubLink("https://hub.example.test", "dG9rZW4tZm9yLXRlc3RzLW9ubHktbm90LWEtc2VjcmV0")
        )
    assertThat(store.phoneId).isEqualTo("0123456789abcdef")
    assertThat(store.lanUrl).isEqualTo(login.url)
    assertThat(store.server).isNull()
    assertThat(store.deviceId).isNull()
    assertThat(underTest.state.value.candidate?.devices?.map { it.did })
        .containsExactly(FakeHub.ECOVACS, FakeHub.ROIDMI)
    assertThat(store.robots.map { it.label }).containsExactly("Robot 1", "Robot 2")
  }

  @Test
  fun givenAPairedHub_whenARobotIsSelected_thenItsStatusComesFromTheHub() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val hub = FakeHub()
    val underTest = session(backgroundScope, store, hub)

    underTest.start()
    underTest.setForeground(true)
    runCurrent()

    assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ECOVACS)
    assertThat(underTest.state.value.status?.activity).isEqualTo(Activity.CLEANING)
    assertThat(hub.calls).contains("GET /api/v1/robots/did-1/status")
  }

  @Test
  fun givenATokenTheHubNoLongerKnows_whenPolled_thenTheAppGoesBackToPairing() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    var revoked = false
    val hub = FakeHub { if (revoked) Answer(401, """{"error":"unauthorized"}""") else null }
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    underTest.setForeground(true)
    runCurrent()
    assertThat(underTest.state.value.device).isNotNull()

    revoked = true
    advanceTimeBy(3_001)
    val calls = hub.calls.size
    advanceTimeBy(30_000)

    assertThat(store.hub).isNull()
    assertThat(store.deviceId).isNull()
    val state = underTest.state.value
    assertThat(state.device).isNull()
    assertThat(state.link).isNull()
    assertThat(state.message).isEqualTo(Message.Done(R.string.pairing_lost))
    assertThat(hub.calls.size).isEqualTo(calls)
  }

  @Test
  fun givenAWrongPassword_whenPairing_thenItSaysSoAndKeepsTheBumperLogin() = runTest {
    val store = MemoryStore(server = Server("http://bumper.test"))
    val underTest =
        session(backgroundScope, store, FakeHub { Answer(401, """{"error":"unauthorized"}""") })

    underTest.pair(login, "Phone 1")
    runCurrent()

    assertThat(underTest.state.value.message).isEqualTo(Message.Failure(Reason.BadLogin))
    assertThat(underTest.state.value.connecting).isFalse()
    assertThat(store.hub).isNull()
    assertThat(store.server).isEqualTo(Server("http://bumper.test"))
  }

  @Test
  fun givenAWrongPasswordWhilePaired_whenListingPhones_thenThePairingStays() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val underTest =
        session(
            backgroundScope,
            store,
            FakeHub { if (it.contains("/lan/")) Answer(401, "{}") else null },
        )
    underTest.start()
    runCurrent()

    underTest.listPhones(login)
    runCurrent()

    assertThat(store.hub).isEqualTo(paired)
    assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ECOVACS)
    assertThat(underTest.state.value.message).isEqualTo(Message.Failure(Reason.BadLogin))
  }

  @Test
  fun givenNamesKeptOnThePhone_whenPaired_thenTheyAreSentAndThenForgotten() = runTest {
    val store = MemoryStore()
    store.renameRoom("mid-1", "1", "Room 1")
    store.renameRoom("mid-1", "2", "Room 2")
    val hub = FakeHub()
    val underTest = session(backgroundScope, store, hub)

    underTest.pair(login, "Phone 1")
    runCurrent()

    assertThat(hub.bodies("POST /api/v1/robots/did-1/room-names").single().toString())
        .isEqualTo("""{"map":"mid-1","names":{"1":"Room 1","2":"Room 2"}}""")
    assertThat(hub.calls).doesNotContain("POST /api/v1/robots/r-1/room-names")
    assertThat(store.keptRoomNames()).isEmpty()
  }

  @Test
  fun givenTheUploadFails_whenStartedAgain_thenTheNamesAreKeptAndSentAgain() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    store.renameRoom("mid-1", "1", "Room 1")
    var down = true
    val hub = FakeHub {
      if (down && it.endsWith("/room-names")) FakeHub.error(503, "busy") else null
    }
    session(backgroundScope, store, hub).start()
    runCurrent()
    assertThat(store.keptRoomNames()).containsKey("mid-1")

    down = false
    session(backgroundScope, store, hub).start()
    runCurrent()

    assertThat(hub.calls.count { it == "POST /api/v1/robots/did-1/room-names" }).isEqualTo(2)
    assertThat(store.keptRoomNames()).isEmpty()
  }

  @Test
  fun givenNamesKeptForSeveralMaps_whenPaired_thenOnlyTheCurrentMapsAreSentAndForgotten() =
      runTest {
        val store = MemoryStore()
        (1..9).forEach { store.renameRoom("mid-old-$it", "1", "Old room $it") }
        store.renameRoom("mid-1", "1", "Room 1")
        val hub = FakeHub()
        val underTest = session(backgroundScope, store, hub)

        underTest.pair(login, "Phone 1")
        runCurrent()

        assertThat(hub.bodies("POST /api/v1/robots/did-1/room-names").map { it.toString() })
            .containsExactly("""{"map":"mid-1","names":{"1":"Room 1"}}""")
        assertThat(store.keptRoomNames().keys).hasSize(9).doesNotContain("mid-1")
        assertThat(store.keptRoomNames()["mid-old-1"]).isEqualTo(mapOf("1" to "Old room 1"))
      }

  @Test
  fun givenAPublicUrlThatIsNotSafe_whenTheHubMovesToIt_thenTheAppKeepsItsUrlAndThePairing() =
      runTest {
        val refused =
            listOf(
                "http://hub.example.test",
                "https://hub.example.other",
                "https://user:secret@hub.example.test",
            )

        refused.forEach { url ->
          val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
          store.lanUrl = login.url
          val hub = FakeHub {
            if (it == "GET /api/v1/hub") Answer(200, """{"public_url":"$url"}""") else null
          }
          val underTest = session(backgroundScope, store, hub)

          underTest.start()
          runCurrent()

          assertThat(store.hub).describedAs(url).isEqualTo(paired)
          assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ECOVACS)
          assertThat(hub.requests).allMatch { it.url().startsWith("https://hub.example.test/") }
        }
      }

  @Test
  fun givenAPairingAnswerWithAPublicUrlOutsideTheLanDomain_whenPaired_thenNothingIsKept() =
      runTest {
        val store = MemoryStore(server = Server("http://bumper.test"))
        val answer =
            FakeHub.example("lan", "pair_response")
                .replace("https://hub.example.test", "https://evil.test")
        val underTest =
            session(
                backgroundScope,
                store,
                FakeHub { if (it == "POST /lan/v1/pair") Answer(201, answer) else null },
            )

        underTest.pair(login, "Phone 1")
        runCurrent()

        assertThat(store.hub).isNull()
        assertThat(store.server).isEqualTo(Server("http://bumper.test"))
        assertThat(underTest.state.value.message).isInstanceOf(Message.Failure::class.java)
        assertThat(underTest.state.value.connecting).isFalse()
      }

  @Test
  fun givenARefusedPublicUrl_whenPaired_thenThePhoneEntryTheHubJustMadeIsDeleted() = runTest {
    val answer =
        FakeHub.example("lan", "pair_response")
            .replace("https://hub.example.test", "https://evil.test")
    val hub = FakeHub { if (it == "POST /lan/v1/pair") Answer(201, answer) else null }
    val underTest = session(backgroundScope, MemoryStore(), hub)

    underTest.pair(login, "Phone 1")
    runCurrent()

    assertThat(hub.calls)
        .containsExactly("POST /lan/v1/pair", "DELETE /lan/v1/phones/0123456789abcdef")
    assertThat(hub.requests.last().headers()["Authorization"].orEmpty().single())
        .startsWith("Basic ")
  }

  @Test
  fun givenTheDeleteFails_whenAPublicUrlIsRefused_thenThePairingStillFailsOnTheUrl() = runTest {
    val answer =
        FakeHub.example("lan", "pair_response")
            .replace("https://hub.example.test", "https://evil.test")
    val hub = FakeHub {
      when {
        it == "POST /lan/v1/pair" -> Answer(201, answer)
        it.startsWith("DELETE") -> FakeHub.error(503, "busy")
        else -> null
      }
    }
    val store = MemoryStore()
    val underTest = session(backgroundScope, store, hub)

    underTest.pair(login, "Phone 1")
    runCurrent()

    assertThat(underTest.state.value.message)
        .isEqualTo(
            Message.Failure(Reason.BadResponse("public_url outside the LAN address's domain"))
        )
    assertThat(store.hub).isNull()
    assertThat(underTest.state.value.connecting).isFalse()
  }

  @Test
  fun givenA401FromSomethingInFrontOfTheHub_whenPolled_thenThePairingStays() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    var swapping = false
    val hub = FakeHub {
      if (swapping) Answer(401, "", mapOf("WWW-Authenticate" to "Basic")) else null
    }
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    underTest.setForeground(true)
    runCurrent()

    swapping = true
    advanceTimeBy(10_000)

    assertThat(store.hub).isEqualTo(paired)
    assertThat(underTest.state.value.link).isEqualTo(Link.Hub(paired))
    assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ECOVACS)
  }

  @Test
  fun givenATokenTheKeystoreCantOpenNow_whenStarted_thenItSaysSoAndLeavesTheTokenAlone() = runTest {
    var cleared = false
    val store =
        object : MemoryStore() {
          override var hub: HubLink?
            get() = throw TokenUnreadable(KeyStoreException("busy"))
            set(_) {
              cleared = true
            }
        }
    val underTest = session(backgroundScope, store, FakeHub())

    underTest.start()
    runCurrent()

    assertThat(underTest.state.value.message).isEqualTo(Message.Failure(Reason.TokenUnreadable))
    assertThat(cleared).isFalse()
  }

  @Test
  fun givenTheHubMovedItsPublicUrl_whenStarted_thenTheAppFollowsIt() = runTest {
    val store = MemoryStore(hub = paired.copy(url = "https://old.example.test"), deviceId = "did-1")
    store.lanUrl = login.url
    val hub = FakeHub()
    val underTest = session(backgroundScope, store, hub)

    underTest.start()
    runCurrent()

    assertThat(store.hub).isEqualTo(paired)
    assertThat(underTest.state.value.link).isEqualTo(Link.Hub(paired))
    assertThat(hub.requests.last().url()).startsWith("https://hub.example.test/")
  }

  @Test
  fun givenAPairedHubAndNoRobotChosen_whenStarted_thenItsRobotsAreOffered() = runTest {
    val store = MemoryStore(hub = paired)
    val underTest = session(backgroundScope, store, FakeHub())

    underTest.start()
    runCurrent()

    val state = underTest.state.value
    assertThat(state.editingConnection).isTrue()
    assertThat(state.candidate?.devices?.map { it.did })
        .containsExactly(FakeHub.ECOVACS, FakeHub.ROIDMI)
  }

  @Test
  fun givenARobotCleaning_whenPolled_thenOnlyTheNewPointsOfItsTrailAreAskedAndAdded() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val more = """{"trace":"trace-1","start":3,"total":4,"points":[[500,600,true]]}"""
    var moved = false
    val hub = FakeHub {
      if (moved && it == "GET /api/v1/robots/did-1/trace") Answer(200, more) else null
    }
    val io = StandardTestDispatcher(testScheduler)
    val underTest =
        Session(backgroundScope, io, store, Network(store, hub = hub, io = io, compute = io)) {
          MapUi(it, it.grid.frame()!!, BlankImage)
        }
    underTest.start()
    underTest.setForeground(true)
    runCurrent()
    underTest.loadMap()
    runCurrent()

    advanceTimeBy(3_001)
    moved = true
    advanceTimeBy(3_000)

    val trail = underTest.state.value.map?.map?.trail
    assertThat(trail?.points?.map { it.at })
        .containsExactly(PointMm(100, 200), PointMm(150, 200), PointMm(400, 600), PointMm(500, 600))
    assertThat(trail?.lines)
        .containsExactly(
            listOf(PointMm(100, 200), PointMm(150, 200)),
            listOf(PointMm(400, 600), PointMm(500, 600)),
        )
    assertThat(
            hub.requests.map { URI(it.url()).rawQuery }.filter { it?.startsWith("since") == true }
        )
        .containsExactly("since=0", "since=3&trace=trace-1")
  }

  @Test
  fun givenTheRoidmiCleaning_whenPolled_thenItMovesOnItsMapAndDrawsItsTrail() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ROIDMI)
    var moved = false
    val hub = FakeHub {
      when {
        it == "GET /api/v1/robots" -> Answer(200, FakeHub.robots("map", "trace"))
        moved && it.endsWith("/positions") ->
            Answer(200, """{"map":"mid-1","robot_mm":[150,250],"posted_at":1,"cadence_s":60}""")
        else -> null
      }
    }
    val io = StandardTestDispatcher(testScheduler)
    val underTest =
        Session(backgroundScope, io, store, Network(store, hub = hub, io = io, compute = io)) {
          MapUi(it, it.grid.frame()!!, BlankImage)
        }
    underTest.start()
    underTest.setForeground(true)
    runCurrent()
    underTest.loadMap()
    runCurrent()

    moved = true
    advanceTimeBy(3_001)

    val map = underTest.state.value.map?.map
    assertThat(map?.positions?.robot).isEqualTo(PointMm(150, 250))
    assertThat(map?.trail?.lines)
        .containsExactly(listOf(PointMm(100, 200), PointMm(150, 200), PointMm(150, 250)))
  }

  @Test
  fun givenATraceReadFailing_whenPolled_thenTheRobotStillMovesAndTheTrailStays() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    var underTest: Session? = null
    var failing = false
    var robotWhenTraceAsked: PointMm? = null
    val hub = FakeHub {
      when {
        !failing -> null
        it.endsWith("/positions") -> Answer(200, """{"map":"mid-1","robot_mm":[700,800]}""")
        it.endsWith("/trace") -> {
          robotWhenTraceAsked = underTest?.state?.value?.map?.map?.positions?.robot
          FakeHub.error(502, "unreachable")
        }
        else -> null
      }
    }
    val io = StandardTestDispatcher(testScheduler)
    underTest =
        Session(backgroundScope, io, store, Network(store, hub = hub, io = io, compute = io)) {
          MapUi(it, it.grid.frame()!!, BlankImage)
        }
    underTest.start()
    underTest.setForeground(true)
    runCurrent()
    underTest.loadMap()
    runCurrent()
    advanceTimeBy(3_001)
    val before = underTest.state.value.map?.map?.trail

    failing = true
    advanceTimeBy(3_000)

    val state = underTest.state.value
    assertThat(robotWhenTraceAsked).isEqualTo(PointMm(700, 800))
    assertThat(state.map?.map?.positions?.robot).isEqualTo(PointMm(700, 800))
    assertThat(state.map?.map?.trail).isEqualTo(before)
    assertThat(before?.points).hasSize(3)
    assertThat(state.statusError).isNull()
  }

  @Test
  fun givenTheMap_whenARoomIsRenamed_thenTheHubKeepsTheName() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val hub = FakeHub()
    val io = StandardTestDispatcher(testScheduler)
    val underTest =
        Session(backgroundScope, io, store, Network(store, hub = hub, io = io, compute = io)) {
          MapUi(it, it.grid.frame()!!, BlankImage)
        }
    underTest.start()
    runCurrent()
    underTest.loadMap()
    runCurrent()
    assertThat(underTest.state.value.roomNames).isEqualTo(mapOf("1" to "Room 1"))

    underTest.renameRoom("1", "Kitchen")
    runCurrent()

    assertThat(hub.bodies("PUT /api/v1/robots/did-1/rooms/1").single().toString())
        .isEqualTo("""{"map":"mid-1","name":"Kitchen"}""")
    assertThat(underTest.state.value.roomNames).isEqualTo(mapOf("1" to "Kitchen"))
    assertThat(underTest.state.value.map?.map?.names).isEqualTo(mapOf("1" to "Kitchen"))
    assertThat(store.keptRoomNames()).isEmpty()
  }

  @Test
  fun givenPhonesListed_whenOneIsRevoked_thenItIsDeletedAndTheListReadAgain() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    store.phoneId = "0123456789abcdef"
    val hub = FakeHub()
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()

    underTest.listPhones(login)
    runCurrent()
    assertThat(underTest.state.value.phones?.mine).isEqualTo("0123456789abcdef")
    underTest.revokePhone("0123456789abcdef")
    runCurrent()

    assertThat(hub.calls.filter { it.contains("/lan/") })
        .containsExactly(
            "GET /lan/v1/phones",
            "DELETE /lan/v1/phones/0123456789abcdef",
            "GET /lan/v1/phones",
        )
    assertThat(underTest.state.value.message).isEqualTo(Message.Done(R.string.done_phone_revoked))
  }

  @Test
  fun givenAStatusInFlight_whenAnotherRobotIsSelected_thenTheLateReplyIsIgnored() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    lateinit var underTest: Session
    var switched = false
    val hub = FakeHub {
      if (it == "GET /api/v1/robots/did-1/status" && !switched) {
        switched = true
        underTest.select(underTest.state.value.devices.single { d -> d.did == FakeHub.ROIDMI })
        Answer(200, FakeHub.example("api", "status").replace("\"cleaning\"", "\"paused\""))
      } else {
        null
      }
    }
    underTest = session(backgroundScope, store, hub)

    underTest.start()
    underTest.setForeground(true)
    runCurrent()

    val state = underTest.state.value
    assertThat(switched).isTrue()
    assertThat(state.device?.did).isEqualTo(FakeHub.ROIDMI)
    assertThat(state.status?.activity).isEqualTo(Activity.CLEANING)
    assertThat(hub.calls).contains("GET /api/v1/robots/r-1/status")
  }

  @Test
  fun givenAMapInFlight_whenAnotherRobotIsSelected_thenTheLateMapIsIgnored() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    lateinit var underTest: Session
    var switched = false
    val hub = FakeHub {
      if (it == "GET /api/v1/robots/did-1/map" && !switched) {
        switched = true
        underTest.select(underTest.state.value.devices.single { d -> d.did == FakeHub.ROIDMI })
      }
      null
    }
    underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()

    underTest.loadMap()
    runCurrent()

    val state = underTest.state.value
    assertThat(switched).isTrue()
    assertThat(state.device?.did).isEqualTo(FakeHub.ROIDMI)
    assertThat(state.map).isNull()
    assertThat(state.mapEmpty).isFalse()
    assertThat(state.mapLoading).isFalse()
  }

  @Test
  fun givenCallsThatFailAfterASwitch_whenTheyEnd_thenTheNewRobotShowsNoError() = runTest {
    val busy = FakeHub.error(503, "busy")
    val malformed = Answer(200, "{}")
    val calls =
        listOf<Triple<String, Answer, (Session) -> Unit>>(
            Triple("PUT /api/v1/robots/did-1/schedules", busy) { s ->
              s.switchSchedule(s.state.value.overview!!.schedules.first(), false)
            },
            Triple("PATCH /api/v1/robots/did-1/settings", busy) { s -> s.setPasses(2) },
            Triple("POST /api/v1/robots/did-1/pause", busy) { s -> s.pause() },
            Triple("GET /api/v1/robots/did-1/settings", malformed) { s -> s.refreshOverview() },
            Triple("GET /api/v1/robots/did-1/map", busy) { s -> s.loadMap(force = true) },
            Triple("GET /api/v1/robots/did-1/map", malformed) { s -> s.loadMap(force = true) },
            Triple("GET /api/v1/robots/did-1/status", busy) { s -> s.setForeground(true) },
        )
    calls.forEach { (call, answer, action) ->
      val case = "$call ${answer.status}"
      val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
      lateinit var underTest: Session
      var armed = false
      val hub = FakeHub {
        if (armed && it == call) {
          armed = false
          underTest.select(underTest.state.value.devices.single { d -> d.did == FakeHub.ROIDMI })
          answer
        } else {
          null
        }
      }
      underTest = session(backgroundScope, store, hub)
      underTest.start()
      runCurrent()

      armed = true
      action(underTest)
      runCurrent()

      val state = underTest.state.value
      assertThat(armed).describedAs(case).isFalse()
      assertThat(state.device?.did).describedAs(case).isEqualTo(FakeHub.ROIDMI)
      assertThat(state.message).describedAs(case).isNull()
      assertThat(state.mapError).describedAs(case).isNull()
      assertThat(state.statusError).describedAs(case).isNull()
      assertThat(state.overview).describedAs(case).isNotNull()
      assertThat(state.overview!!.schedules).describedAs(case).isEmpty()
      assertThat(state.overview!!.consumables).describedAs(case).isEmpty()
    }
  }

  @Test
  fun givenATokenTheHubNoLongerKnows_whenAWriteOrItsFollowUpRead_thenTheAppGoesBackToPairing() =
      runTest {
        val draft = ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1), etag = "etag-1")
        val schedules = "PUT /api/v1/robots/did-1/schedules"
        val zones = "PUT /api/v1/robots/did-1/zones"
        val pause = "POST /api/v1/robots/did-1/pause"
        val reset = "POST /api/v1/robots/did-1/consumables/main_brush/reset"
        val writes =
            listOf<Triple<String, Boolean, (Session) -> Unit>>(
                Triple(schedules, false) { s ->
                  s.switchSchedule(s.state.value.overview!!.schedules.first(), false)
                },
                Triple(schedules, true) { s ->
                  s.switchSchedule(s.state.value.overview!!.schedules.first(), false)
                },
                Triple(schedules, false) { s ->
                  s.deleteSchedule(s.state.value.overview!!.schedules.first().sid)
                },
                Triple(zones, false) { s -> s.saveZones(draft) },
                Triple(zones, true) { s -> s.saveZones(draft) },
                Triple(pause, true) { s -> s.pause() },
                Triple("PATCH /api/v1/robots/did-1/settings", false) { s -> s.setPasses(2) },
                Triple(reset, false) { s -> s.resetConsumable(ConsumableType.MAIN_BRUSH) },
                Triple(reset, true) { s -> s.resetConsumable(ConsumableType.MAIN_BRUSH) },
            )
        writes.forEach { (write, afterIt, action) ->
          val case = if (afterIt) "the read after $write" else write
          val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
          var armed = false
          var written = false
          val hub = FakeHub {
            val revoked = armed && if (afterIt) written && it.startsWith("GET ") else it == write
            if (armed && it == write) written = true
            if (revoked) Answer(401, FakeHub.example("api", "unauthorized")) else null
          }
          val underTest = session(backgroundScope, store, hub)
          underTest.start()
          runCurrent()

          armed = true
          action(underTest)
          runCurrent()

          val state = underTest.state.value
          assertThat(written).describedAs(case).isTrue()
          assertThat(store.hub).describedAs(case).isNull()
          assertThat(state.link).describedAs(case).isNull()
          assertThat(state.device).describedAs(case).isNull()
          assertThat(state.message).describedAs(case).isEqualTo(Message.Done(R.string.pairing_lost))
        }
      }

  @Test
  fun givenAStatusPollThatFailsAfterASwitch_whenItEnds_thenTheNewRobotHasNoStatusError() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    lateinit var underTest: Session
    var armed = false
    val hub = FakeHub {
      when {
        armed && it == "GET /api/v1/robots/did-1/status" -> {
          armed = false
          underTest.select(underTest.state.value.devices.single { d -> d.did == FakeHub.ROIDMI })
          underTest.setForeground(false)
          FakeHub.error(503, "busy")
        }
        it == "GET /api/v1/robots/r-1/status" -> FakeHub.error(502, "unreachable")
        else -> null
      }
    }
    underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()

    armed = true
    underTest.setForeground(true)
    runCurrent()

    assertThat(armed).isFalse()
    assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ROIDMI)
    assertThat(underTest.state.value.statusError).isNull()
  }

  @Test
  fun givenAMapThatFailsToDrawAfterASwitch_whenItEnds_thenTheNewRobotShowsNoError() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    lateinit var underTest: Session
    var drawn = 0
    underTest =
        session(backgroundScope, store, FakeHub()) {
          if (drawn++ == 0) {
            underTest.select(underTest.state.value.devices.single { d -> d.did == FakeHub.ROIDMI })
            throw IllegalArgumentException("not drawable")
          }
          null
        }
    underTest.start()
    runCurrent()

    underTest.loadMap()
    runCurrent()

    val state = underTest.state.value
    assertThat(drawn).isEqualTo(1)
    assertThat(state.device?.did).isEqualTo(FakeHub.ROIDMI)
    assertThat(state.mapError).isNull()
    assertThat(state.message).isNull()
  }

  @Test
  fun givenNoGoEditsAndAMap_whenAnotherRobotIsSelected_thenNothingOfTheFirstStays() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val hub = FakeHub()
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()
    underTest.editZones(ZoneDraft("mid-1", emptyList(), MmRect(0, 0, 1, 1)))
    underTest.loadMap()
    runCurrent()
    assertThat(underTest.state.value.mapEmpty).isTrue()
    assertThat(underTest.state.value.overview!!.schedules).isNotEmpty()
    assertThat(underTest.state.value.overview!!.consumables).isNotEmpty()

    underTest.select(underTest.state.value.devices.single { it.did == FakeHub.ROIDMI })
    runCurrent()

    val state = underTest.state.value
    assertThat(state.device?.did).isEqualTo(FakeHub.ROIDMI)
    assertThat(state.zoneDraft).isNull()
    assertThat(state.map).isNull()
    assertThat(state.mapEmpty).isFalse()
    assertThat(state.overview).isNotNull()
    assertThat(state.overview!!.schedules).isEmpty()
    assertThat(state.overview!!.consumables).isEmpty()
    assertThat(hub.calls).allMatch { it.startsWith("GET ") }
  }

  @Test
  fun givenARobotChosenFromTheMenu_whenTheAppStartsAgain_thenItOpensOnThatRobot() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    val first = session(backgroundScope, store, FakeHub())
    first.start()
    runCurrent()

    first.select(first.state.value.devices.single { it.did == FakeHub.ROIDMI })
    val underTest = session(backgroundScope, store, FakeHub())
    underTest.start()
    runCurrent()

    assertThat(store.deviceId).isEqualTo(FakeHub.ROIDMI)
    assertThat(underTest.state.value.device?.did).isEqualTo(FakeHub.ROIDMI)
  }

  @Test
  fun givenTheRobotMenuOpened_whenTheRobotsAreListedAgain_thenOnlyTheListChanges() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    var offline = false
    val hub = FakeHub {
      if (it == "GET /api/v1/robots" && offline) {
        Answer(
            200,
            FakeHub.ROBOTS.replace("\"model-2\",\"online\":true", "\"model-2\",\"online\":false"),
        )
      } else {
        null
      }
    }
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()
    val device = underTest.state.value.device

    offline = true
    underTest.refreshRobots()
    runCurrent()

    val state = underTest.state.value
    assertThat(state.devices.single { it.did == FakeHub.ROIDMI }.online).isFalse()
    assertThat(state.device).isSameAs(device)
  }

  @Test
  fun givenTheRobotListFailsOrIsMalformed_whenListedAgain_thenNothingChangesAndNothingIsShown() =
      runTest {
        val answers = listOf(FakeHub.error(503, "busy"), Answer(200, """{"robots":[{}]}"""))
        answers.forEach { failure ->
          val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
          var failing = false
          val hub = FakeHub { if (it == "GET /api/v1/robots" && failing) failure else null }
          val underTest = session(backgroundScope, store, hub)
          underTest.start()
          runCurrent()
          val before = underTest.state.value

          failing = true
          underTest.refreshRobots()
          runCurrent()

          assertThat(underTest.state.value).describedAs(failure.body).isEqualTo(before)
          assertThat(store.hub).isEqualTo(paired)
        }
      }

  @Test
  fun givenThePhoneWasRevoked_whenTheRobotsAreListedAgain_thenThePairingIsDropped() = runTest {
    val store = MemoryStore(hub = paired, deviceId = FakeHub.ECOVACS)
    var revoked = false
    val hub = FakeHub {
      if (it == "GET /api/v1/robots" && revoked) Answer(401, FakeHub.example("api", "unauthorized"))
      else null
    }
    val underTest = session(backgroundScope, store, hub)
    underTest.start()
    runCurrent()

    revoked = true
    underTest.refreshRobots()
    runCurrent()

    assertThat(store.hub).isNull()
    assertThat(underTest.state.value.device).isNull()
    assertThat(underTest.state.value.message).isEqualTo(Message.Done(R.string.pairing_lost))
  }
}
