package com.velo.bumperapp.ui

import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionTest {
  private val deviceA = FakeBumper.DEVICE
  private val deviceB = FakeBumper.DEVICE.copy(did = "did-2", serial = "SERIAL2")

  /** A robot that answers the fake map and reports `state`, refusing every other read. */
  private fun robot(state: String) = FakeBumper { name, data ->
    when (name) {
      "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"$state"}""")
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

  private val robotA = robot("idle")
  private val robotB = robot("goCharging")

  private fun FakeBumper.polls() = commands.count {
    it.get("cmdName").asString == "getCleanInfo_V2"
  }

  private class MemoryStore : SessionStore {
    override var server: Server? = null
    override var deviceId: String? = null

    override fun roomNames(mid: String) = emptyMap<String, String>()

    override fun renameRoom(mid: String, mssid: String, name: String) {}
  }

  private fun TestScope.session(
      scope: CoroutineScope,
      render: suspend (RobotMap) -> MapUi?,
  ): Session {
    val io = StandardTestDispatcher(testScheduler)
    val fakes = mapOf(deviceA.did to robotA, deviceB.did to robotB)
    val session =
        Session(
            scope = scope,
            io = io,
            store = MemoryStore(),
            devices = { listOf(deviceA, deviceB) },
            robotFor = { server, device ->
              Robot(fakes.getValue(device.did).client(server), device, io)
            },
            render = render,
        )
    session.connect(Server("http://bumper.test"))
    runCurrent()
    return session
  }

  @Test
  fun givenSelectedRobot_whenForegroundChanges_thenPollingStartsAndStops() = runTest {
    val underTest = session(backgroundScope) { null }
    underTest.select(deviceA)
    runCurrent()
    assertThat(robotA.polls()).isZero()

    underTest.setForeground(true)
    runCurrent()
    advanceTimeBy(3_001)
    assertThat(robotA.polls()).isEqualTo(2)
    assertThat(underTest.state.value.status?.activity).isEqualTo(Activity.IDLE)

    underTest.setForeground(false)
    advanceTimeBy(30_000)
    assertThat(robotA.polls()).isEqualTo(2)
  }

  @Test
  fun givenMapLoadingForA_whenBSelected_thenAsWorkIsCancelledAndNeverLands() = runTest {
    var renderCancelled = false
    val underTest =
        session(backgroundScope) {
          try {
            awaitCancellation()
          } finally {
            renderCancelled = true
          }
        }
    underTest.select(deviceA)
    underTest.setForeground(true)
    underTest.loadMap()
    runCurrent()
    assertThat(underTest.state.value.mapLoading).isTrue()
    val history = mutableListOf<UiState>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      underTest.state.collect { history += it }
    }
    val pollsOfA = robotA.polls()

    underTest.select(deviceB)
    advanceTimeBy(30_000)

    assertThat(renderCancelled).isTrue()
    assertThat(robotA.polls()).isEqualTo(pollsOfA)
    assertThat(robotB.polls()).isGreaterThan(1)
    val afterB = history.dropWhile { it.device != deviceB }
    assertThat(afterB).isNotEmpty().allSatisfy {
      assertThat(it.device).isEqualTo(deviceB)
      assertThat(it.status?.activity).isIn(null, Activity.RETURNING)
      assertThat(it.map).isNull()
      assertThat(it.mapEmpty).isFalse()
      assertThat(it.mapLoading).isFalse()
    }
  }

  @Test
  fun givenConnectedServer_whenNoRobotSelected_thenNothingIsSaved() = runTest {
    val store = MemoryStore()
    val underTest =
        Session(
            backgroundScope,
            StandardTestDispatcher(testScheduler),
            store,
            { listOf(deviceA) },
            { _, _ -> error("unused") },
        ) {
          null
        }

    underTest.connect(Server("http://bumper.test"))
    runCurrent()

    assertThat(underTest.state.value.candidate?.devices).containsExactly(deviceA)
    assertThat(store.server).isNull()
  }
}
