package com.velo.bumperapp.ui

import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.BumperException.Reason
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.map.PointMm
import com.velo.bumperapp.map.RobotMap
import com.velo.bumperapp.map.ZoneDraft
import com.velo.bumperapp.model.Activity
import com.velo.bumperapp.model.ClockTime
import com.velo.bumperapp.model.Link
import com.velo.bumperapp.model.Server
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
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
      "clean_V2" -> FakeBumper.ok("{}")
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

  /** Holds every dispatched block until [release]: a network call that has not returned yet. */
  private class HeldDispatcher : CoroutineDispatcher() {
    private val held = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
      held += block
    }

    fun release() {
      while (held.isNotEmpty()) held.removeFirst().run()
    }

    val size: Int
      get() = held.size

    fun releaseOne() = held.removeFirst().run()

    fun releaseAllButOldest() {
      while (held.size > 1) held.removeAt(1).run()
    }

    fun releaseFrom(index: Int) {
      while (held.size > index) held.removeAt(index).run()
    }
  }

  private class ScheduleRobot {
    var minute = 15
    var enabled = true
    var sid = SCHEDULE
    var writesFail = false
    var refusalBreaksReads = true
    var callsPerOverview = 0
    private var readsFail = false

    val fake = FakeBumper { name, data ->
      when {
        name == "getSched_V2" && !readsFail ->
            FakeBumper.ok(
                """[{${if (sid.isEmpty()) "" else "\"sid\":\"$sid\","}
                  "enable":${if (enabled) 1 else 0},"repeat":"1111111","hour":3,"minute":$minute,
                  "mid":"mid-1","content":{"name":"clean",
                  "jsonStr":"{\"router\":\"plan\",\"content\":{\"type\":\"auto\"}}"}}]"""
            )
        name == "setSched_V2" && !writesFail -> FakeBumper.ok("{}")
        name == "setSched_V2" -> REFUSED.also { readsFail = refusalBreaksReads }
        name == "getSched_V2" -> 502 to "Bad Gateway"
        else -> FakeBumper.map(name, data)?.let { FakeBumper.ok(it) } ?: REFUSED
      }
    }

    fun writes() = fake.commands.count { it.get("cmdName").asString == "setSched_V2" }
  }

  private fun UiState.schedule() = overview?.schedules?.single()

  private fun TestScope.scheduleSession(robot: ScheduleRobot, network: HeldDispatcher): Session {
    val session = session(backgroundScope, robot.fake, network) { null }
    session.select(deviceA)
    settle(network)
    val before = robot.fake.commands.size
    session.refreshOverview()
    settle(network)
    robot.callsPerOverview = robot.fake.commands.size - before
    return session
  }

  private fun TestScope.answerAndHold(network: HeldDispatcher, robot: ScheduleRobot, calls: Int) {
    val target = robot.fake.commands.size + calls
    repeat(500) {
      if (network.size > 0) network.releaseOne() else runCurrent()
      if (robot.fake.commands.size >= target) return
    }
    error("never answered")
  }

  private fun TestScope.settleNewerThan(network: HeldDispatcher, kept: Int, done: () -> Boolean) {
    repeat(50) {
      runCurrent()
      if (done()) return
      network.releaseFrom(kept)
    }
    error("never settled")
  }

  /** A robot cleaning on a map whose id is `mid`; its zones and position depend on the map. */
  private class MapRobot {
    var mid = "mid-1"
    var writesThrow = false
    var unauthorizedAfterWrite = false
    private var written = false

    private fun offset(mid: String) = if (mid == "mid-1") 0 else 5_000

    val fake = FakeBumper { name, data ->
      val asked = data.get("mid")?.asString ?: mid
      val o = offset(asked)
      when {
        unauthorizedAfterWrite && written -> 401 to "{}"
        name == "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"clean"}""")
        name == "setMapSubSet" && writesThrow -> throw IllegalArgumentException("unexpected")
        name == "setMapSubSet" -> FakeBumper.ok("{}").also { written = true }
        name == "getCachedMapInfo" -> FakeBumper.ok("""{"info":[{"mid":"$mid","using":1}]}""")
        name == "getMapSubSet" && data.get("type").asString == "vw" ->
            FakeBumper.ok("""{"value":"[$o,0,$o,100,${o + 100},100,${o + 100},0]"}""")
        name == "getPos_V2" ->
            FakeBumper.ok("""{"deebotPos":{"x":$o,"y":0,"invalid":0},"chargePos":[]}""")
        else ->
            FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
                ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
      }
    }
  }

  private val drawn: suspend (RobotMap) -> MapUi? = { map ->
    map.grid.frame()?.let { MapUi(map, it, BlankImage) }
  }

  private fun TestScope.settleKeepingOldestInFlight(network: HeldDispatcher, done: () -> Boolean) {
    repeat(50) {
      runCurrent()
      if (done()) return
      network.releaseAllButOldest()
    }
    error("never settled")
  }

  private fun TestScope.settle(network: HeldDispatcher) {
    repeat(50) {
      runCurrent()
      network.release()
    }
    runCurrent()
  }

  private fun TestScope.session(
      scope: CoroutineScope,
      fakeA: FakeBumper = robotA,
      ioOfA: CoroutineDispatcher? = null,
      render: suspend (RobotMap) -> MapUi?,
  ): Session {
    val io = StandardTestDispatcher(testScheduler)
    val fakes = mapOf(deviceA.did to fakeA, deviceB.did to robotB)
    val store = MemoryStore()
    val session =
        Session(
            scope = scope,
            io = io,
            store = store,
            remote =
                BumperRemote({ listOf(deviceA, deviceB) }, store) { server, device ->
                  val robotIo = if (device == deviceA) ioOfA ?: io else io
                  Robot(fakes.getValue(device.did).client(server), device, robotIo, io)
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
  fun givenMapLoadingForA_whenBSelected_thenTheCancellationIsNoMapError() = runTest {
    val underTest = session(backgroundScope) { awaitCancellation() }
    underTest.select(deviceA)
    underTest.loadMap()
    runCurrent()
    assertThat(underTest.state.value.mapLoading).isTrue()

    underTest.select(deviceB)
    runCurrent()

    val state = underTest.state.value
    assertThat(state.device).isEqualTo(deviceB)
    assertThat(state.mapError).isNull()
    assertThat(state.message).isNull()
  }

  @Test
  fun givenPollAndCommandOfAInFlight_whenBSelected_thenTheirAnswersNeverLand() = runTest {
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, ioOfA = network) { null }
    underTest.select(deviceA)
    underTest.setForeground(true)
    underTest.cleanAll()
    runCurrent()
    val history = mutableListOf<UiState>()
    backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
      underTest.state.collect { history += it }
    }

    underTest.select(deviceB)
    runCurrent()
    network.release()
    advanceTimeBy(10_000)

    assertThat(history.map { it.status?.activity }).doesNotContain(Activity.IDLE)
    assertThat(history.map { it.message }).containsOnlyNulls()
    assertThat(underTest.state.value.status?.activity).isEqualTo(Activity.RETURNING)
  }

  @Test
  fun givenCommandAccepted_whenFollowUpStatusFails_thenTheDoneMessageStays() = runTest {
    val fake = FakeBumper { name, _ ->
      if (name == "getCleanInfo_V2") 502 to "Bad Gateway" else FakeBumper.ok("{}")
    }
    val underTest = session(backgroundScope, fakeA = fake) { null }
    underTest.select(deviceA)
    runCurrent()
    underTest.messageShown()

    underTest.cleanAll()
    runCurrent()

    assertThat(underTest.state.value.message).isEqualTo(Message.Done(R.string.done_started))
    assertThat(fake.polls()).isEqualTo(1)
  }

  @Test
  fun givenTwoReloads_whenTheOlderAnswersLast_thenTheNewerStays() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    underTest.refreshOverview()
    answerAndHold(network, robot, robot.callsPerOverview - 1)
    runCurrent()
    val older = network.size
    assertThat(older).isEqualTo(1)

    underTest.refreshOverview()
    robot.minute = 20
    settleNewerThan(network, older) { underTest.state.value.schedule()?.time?.minute == 20 }
    robot.minute = 15
    settle(network)

    assertThat(underTest.state.value.schedule()?.time).isEqualTo(ClockTime(3, 20))
  }

  @Test
  fun givenASwitchBeingWritten_whenTheListIsReloaded_thenItKeepsShowingTheNewValue() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    underTest.switchSchedule(underTest.state.value.schedule()!!, false)
    runCurrent()
    val writing = network.size
    val reloaded = robot.fake.commands.size + robot.callsPerOverview

    underTest.refreshOverview()
    settleNewerThan(network, writing) {
      robot.fake.commands.size >= reloaded && network.size == writing
    }

    assertThat(robot.writes()).isZero()
    assertThat(underTest.state.value.schedule()?.enabled).isFalse()
    settle(network)
  }

  @Test
  fun givenASwitchTheRobotRefuses_whenTheListCannotBeReloaded_thenTheOldValueComesBack() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    robot.writesFail = true

    underTest.switchSchedule(underTest.state.value.schedule()!!, false)
    runCurrent()
    assertThat(underTest.state.value.schedule()?.enabled).isFalse()
    settle(network)

    assertThat(robot.writes()).isEqualTo(1)
    assertThat(underTest.state.value.schedule()?.enabled).isTrue()
  }

  @Test
  fun givenASwitchTheRobotRefuses_whenTheListIsReloaded_thenItShowsTheRobotsValue() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    robot.writesFail = true
    robot.refusalBreaksReads = false

    underTest.switchSchedule(underTest.state.value.schedule()!!, false)
    settle(network)

    assertThat(robot.writes()).isEqualTo(1)
    assertThat(underTest.state.value.schedule()?.enabled).isTrue()
  }

  @Test
  fun givenASwitchTheRobotRefuses_whenTheListIsStillReloading_thenTheFailureAlreadyShows() =
      runTest {
        val robot = ScheduleRobot()
        val network = HeldDispatcher()
        val underTest = scheduleSession(robot, network)
        robot.writesFail = true
        robot.refusalBreaksReads = false

        underTest.switchSchedule(underTest.state.value.schedule()!!, false)
        answerAndHold(network, robot, 2)
        runCurrent()

        assertThat(robot.writes()).isEqualTo(1)
        assertThat(network.size).isGreaterThan(0)
        assertThat(underTest.state.value.message).isInstanceOf(Message.Failure::class.java)
      }

  @Test
  fun givenASwitchTheRobotTook_whenTheRobotChangesItLater_thenARefreshShowsTheRobotsValue() =
      runTest {
        val robot = ScheduleRobot()
        val network = HeldDispatcher()
        val underTest = scheduleSession(robot, network)
        underTest.switchSchedule(underTest.state.value.schedule()!!, false)
        robot.enabled = false
        settle(network)
        assertThat(underTest.state.value.schedule()?.enabled).isFalse()

        robot.enabled = true
        underTest.refreshOverview()
        settle(network)

        assertThat(underTest.state.value.schedule()?.enabled).isTrue()
      }

  @Test
  fun givenAReloadStartedBeforeASwitch_whenItAnswersMidWrite_thenTheNewValueStays() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    underTest.refreshOverview()
    answerAndHold(network, robot, robot.callsPerOverview - 1)
    runCurrent()
    assertThat(network.size).isEqualTo(1)
    val reloaded = robot.fake.commands.size + 1

    underTest.switchSchedule(underTest.state.value.schedule()!!, false)
    runCurrent()
    network.releaseOne()
    runCurrent()

    assertThat(robot.fake.commands.size).isEqualTo(reloaded)
    assertThat(robot.writes()).isZero()
    assertThat(underTest.state.value.schedule()?.enabled).isFalse()
    settle(network)
  }

  @Test
  fun givenAScheduleWithoutASid_whenSwitchedOrDeleted_thenNothingIsSent() = runTest {
    val robot = ScheduleRobot()
    robot.sid = ""
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    val schedule = underTest.state.value.schedule()!!
    assertThat(schedule.sid).isEmpty()

    underTest.switchSchedule(schedule, false)
    underTest.deleteSchedule(schedule.sid)
    settle(network)

    assertThat(robot.writes()).isZero()
    assertThat(underTest.state.value.schedule()?.enabled).isTrue()
  }

  @Test
  fun givenTwoSwitchesOfOneSchedule_whenTheFirstIsStillBeingWritten_thenOneWriteIsSent() = runTest {
    val robot = ScheduleRobot()
    val network = HeldDispatcher()
    val underTest = scheduleSession(robot, network)
    val schedule = underTest.state.value.schedule()!!

    underTest.switchSchedule(schedule, false)
    underTest.switchSchedule(schedule, true)
    settle(network)

    assertThat(robot.writes()).isEqualTo(1)
  }

  @Test
  fun givenAGestureDroppedByAReload_whenNoticed_thenTheMessageSaysTheMapChanged() = runTest {
    val underTest = session(backgroundScope) { null }

    underTest.gestureDropped()

    assertThat(underTest.state.value.message).isEqualTo(Message.MapChangedMidGesture)
  }

  @Test
  fun givenConnectedServer_whenNoRobotSelected_thenNothingIsSaved() = runTest {
    val store = MemoryStore()
    val underTest =
        Session(
            backgroundScope,
            StandardTestDispatcher(testScheduler),
            store,
            BumperRemote({ listOf(deviceA) }, store) { _, _ -> error("unused") },
        ) {
          null
        }

    underTest.connect(Server("http://bumper.test"))
    runCurrent()

    assertThat(underTest.state.value.candidate?.devices).containsExactly(deviceA)
    assertThat(store.server).isNull()
  }

  @Test
  fun givenZonesRequestedForAMap_whenAnotherMapLoadsFirst_thenTheLateZonesAreDropped() = runTest {
    val robot = MapRobot()
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, robot.fake, network, drawn)
    underTest.select(deviceA)
    underTest.loadMap()
    settle(network)
    assertThat(underTest.state.value.map?.map?.mid).isEqualTo("mid-1")

    underTest.saveZones(underTest.draft().deleted(0))
    runCurrent()
    while (robot.fake.commands.none { it.get("cmdName").asString == "setMapSubSet" }) {
      network.releaseOne()
      runCurrent()
    }
    robot.mid = "mid-2"
    underTest.loadMap(force = true)
    settleKeepingOldestInFlight(network) { underTest.state.value.map?.map?.mid == "mid-2" }
    settle(network)

    val zones = underTest.state.value.map!!.map.zones
    assertThat(zones.single().polygon.first()).isEqualTo(PointMm(5_000, 0))
  }

  @Test
  fun givenTheMapIsLoading_whenZonesAreSaved_thenNothingIsSent() = runTest {
    val robot = MapRobot()
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, robot.fake, network, drawn)
    underTest.select(deviceA)
    underTest.loadMap()
    settle(network)
    val draft = underTest.draft().deleted(0)
    underTest.loadMap(force = true)
    runCurrent()

    underTest.saveZones(draft)
    settle(network)

    assertThat(robot.fake.commands.map { it.get("cmdName").asString })
        .doesNotContain("setMapSubSet")
    assertThat(underTest.state.value.zonesSaving).isFalse()
  }

  @Test
  fun givenAnUnexpectedErrorWhileWriting_whenSaved_thenSavingEndsAndTheFailureShows() = runTest {
    val robot = MapRobot()
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, robot.fake, network, drawn)
    underTest.select(deviceA)
    underTest.loadMap()
    settle(network)
    robot.writesThrow = true

    underTest.saveZones(underTest.draft().deleted(0))
    settle(network)

    assertThat(underTest.state.value.zonesSaving).isFalse()
    assertThat(underTest.state.value.message).isInstanceOf(Message.Failure::class.java)
  }

  @Test
  fun givenABumperLogin_whenTheZonesReadBackIsRefused_thenTheMapSaysSoAndTheLoginStays() = runTest {
    val robot = MapRobot()
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, robot.fake, network, drawn)
    underTest.select(deviceA)
    underTest.loadMap()
    settle(network)
    robot.unauthorizedAfterWrite = true

    underTest.saveZones(underTest.draft().deleted(0))
    settle(network)

    val state = underTest.state.value
    assertThat(state.link).isEqualTo(Link.Bumper(Server("http://bumper.test")))
    assertThat(state.device).isEqualTo(deviceA)
    assertThat(state.zonesSaving).isFalse()
    assertThat(state.map).isNull()
    assertThat(state.mapError).isEqualTo(Reason.Unauthorized)
  }

  private fun Session.draft() =
      state.value.map!!.let { ZoneDraft.of(it.map.mid, it.map.zones, it.frame.bounds) }

  @Test
  fun givenPositionsRequestedForAMap_whenAnotherMapLoadsFirst_thenTheyAreDropped() = runTest {
    val robot = MapRobot()
    val network = HeldDispatcher()
    val underTest = session(backgroundScope, robot.fake, network, drawn)
    underTest.select(deviceA)
    underTest.loadMap()
    settle(network)

    underTest.setForeground(true)
    runCurrent()
    while (underTest.state.value.status == null || network.size != 1) {
      network.releaseOne()
      runCurrent()
    }
    robot.mid = "mid-2"
    underTest.loadMap(force = true)
    settleKeepingOldestInFlight(network) { underTest.state.value.map?.map?.mid == "mid-2" }
    settle(network)

    assertThat(underTest.state.value.map!!.map.positions.robot).isEqualTo(PointMm(5_000, 0))
  }

  @Test
  fun givenRenderingFails_whenMapLoaded_thenTheMapErrorIsSetAndLoadingStops() = runTest {
    val underTest = session(backgroundScope) { error("cannot draw") }
    underTest.select(deviceA)
    underTest.loadMap()
    runCurrent()

    val state = underTest.state.value
    assertThat(state.mapError).isNotNull()
    assertThat(state.mapLoading).isFalse()
    assertThat(state.map).isNull()
  }

  @Test
  fun givenMapShown_whenReloadFails_thenTheFailureShows() = runTest {
    var renders = 0
    val underTest =
        session(backgroundScope, MapRobot().fake) { map ->
          renders++
          if (renders > 1) error("cannot draw") else drawn(map)
        }
    underTest.select(deviceA)
    underTest.loadMap()
    runCurrent()
    assertThat(underTest.state.value.map?.map?.mid).isEqualTo("mid-1")

    underTest.loadMap(force = true)
    runCurrent()

    val state = underTest.state.value
    assertThat(state.map?.map?.mid).isEqualTo("mid-1")
    assertThat(state.message).isInstanceOf(Message.Failure::class.java)
    assertThat(state.mapError).isNull()
    assertThat(state.mapLoading).isFalse()
  }

  private companion object {
    const val SCHEDULE = "17000000000010"
    val REFUSED = 200 to """{"ret":"fail","debug":"refused"}"""
  }
}
