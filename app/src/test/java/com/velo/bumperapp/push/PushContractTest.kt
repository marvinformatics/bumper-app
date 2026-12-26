package com.velo.bumperapp.push

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** The app reads every push the watcher's contract fixtures describe. */
class PushContractTest {
  private val contract = Path.of(System.getProperty("repo.root"), "contract", "push")

  private fun fixture(name: String): JsonObject =
      JsonParser.parseString(contract.resolve("$name.json").toFile().readText())
          .asJsonObject
          .getAsJsonObject("message")

  private fun parsed(name: String): PushMessage? =
      PushMessage.of(
          fixture(name).getAsJsonObject("data").entrySet().associate { it.key to it.value.asString }
      )

  @Test
  fun givenTheFinishedFixture_whenRead_thenGivesAreaAndTime() {
    assertThat(parsed("finished"))
        .isEqualTo(PushMessage.Finished("1700000000", 42, 2460, ROBOT, at = AT))
  }

  @Test
  fun givenTheErrorFixture_whenRead_thenGivesTheCode() {
    assertThat(parsed("error")).isEqualTo(PushMessage.Error("1700000000", 105, ROBOT, at = AT))
  }

  @Test
  fun givenTheErrorWithAnAlertFixture_whenRead_thenGivesTheAlertId() {
    assertThat(parsed("error_alert"))
        .isEqualTo(PushMessage.Error("1700000000", 105, ROBOT, alert = "alert-1", at = AT))
  }

  @Test
  fun givenTheResumedFixture_whenRead_thenGivesTheTry() {
    assertThat(parsed("resumed")).isEqualTo(PushMessage.Resumed("1700000000", 105, 1, 2, ROBOT))
  }

  @Test
  fun givenTheGaveUpFixture_whenRead_thenGivesTheTries() {
    assertThat(parsed("gave_up")).isEqualTo(PushMessage.GaveUp("1700000000", 105, 2, ROBOT))
  }

  @Test
  fun givenTheLowBatteryFixture_whenRead_thenGivesTheCodeAndBattery() {
    assertThat(parsed("low_battery"))
        .isEqualTo(PushMessage.LowBattery("1700000000", 105, 14, ROBOT, at = AT + 300))
  }

  @Test
  fun givenTheDockingFixture_whenRead_thenGivesTheCodeAndTry() {
    assertThat(parsed("docking")).isEqualTo(PushMessage.Docking("1700000000", 102, 1, 2, ROBOT))
  }

  @Test
  fun givenTheNotResumedFixture_whenRead_thenGivesTheCode() {
    assertThat(parsed("not_resumed")).isEqualTo(PushMessage.NotResumed("1700000000", 105, ROBOT))
  }

  @Test
  fun givenTheUnreachableFixture_whenRead_thenGivesWhenTheRobotWasLastSeenAndTheAlertId() {
    assertThat(parsed("unreachable"))
        .isEqualTo(PushMessage.Unreachable("1700000000", AT, ROBOT, "alert-1", AT + 600))
  }

  @Test
  fun givenTheReachableFixture_whenRead_thenSaysTheCleanEndedOutOfReach() {
    assertThat(parsed("reachable"))
        .isEqualTo(PushMessage.Reachable("1700000000", true, ROBOT, AT + 900))
  }

  @Test
  fun givenEveryFixture_whenListed_thenEachIsOneThisTestReads() {
    val names = Files.list(contract).use { files -> files.map { it.name }.toList() }

    assertThat(names)
        .containsExactlyInAnyOrder(
            "finished.json",
            "error.json",
            "error_alert.json",
            "resumed.json",
            "docking.json",
            "low_battery.json",
            "not_resumed.json",
            "gave_up.json",
            "unreachable.json",
            "reachable.json",
        )
  }

  @Test
  fun givenEveryFixture_whenRead_thenGoesToTheTopicTheAppSubscribesTo() {
    listOf(
            "finished",
            "error",
            "error_alert",
            "resumed",
            "docking",
            "low_battery",
            "not_resumed",
            "gave_up",
            "unreachable",
            "reachable",
        )
        .forEach {
          assertThat(fixture(it)["topic"].asString).`as`(it).isEqualTo(Push.TOPIC)
        }
  }

  @Test
  fun givenAPushFromBeforeTheHub_whenRead_thenItHasNoRobot() {
    val data = mapOf("type" to "error", "job" to "1700000000", "code" to "105")

    assertThat(PushMessage.of(data)?.robot).isEmpty()
  }

  private companion object {
    const val ROBOT = "did-1"
    const val AT = 1766316000L
  }
}
