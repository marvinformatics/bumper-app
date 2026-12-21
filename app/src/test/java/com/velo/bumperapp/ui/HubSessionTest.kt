package com.velo.bumperapp.ui

import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.hub.Answer
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.model.LanLogin
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.robot.Network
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
  ): Session {
    val io = StandardTestDispatcher(testScheduler)
    return Session(scope, io, store, Network(store, hub = hub, lan = hub, io = io, compute = io)) {
      null
    }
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
  fun givenTheHubMovedItsPublicUrl_whenStarted_thenTheAppFollowsIt() = runTest {
    val store = MemoryStore(hub = paired.copy(url = "https://old.example.test"), deviceId = "did-1")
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
}
