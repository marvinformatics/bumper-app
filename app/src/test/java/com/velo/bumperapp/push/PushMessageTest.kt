package com.velo.bumperapp.push

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Pushes the app can't read are dropped, and a build without config leaves push off. */
class PushMessageTest {
  @Test
  fun givenAnUnknownType_whenRead_thenItIsAnUnknownPushForItsJobAndRobot() {
    val data = mapOf("type" to "warning", "job" to "1", "robot" to "r-1", "alert" to "a-1")

    assertThat(PushMessage.of(data)).isEqualTo(PushMessage.Unknown("1", "warning", "r-1", "a-1"))
  }

  @Test
  fun givenNoType_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("job" to "1"))).isNull()
    assertThat(PushMessage.of(mapOf("type" to " ", "job" to "1"))).isNull()
  }

  @Test
  fun givenAnUnreachablePushWithAnUnreadableLastSeenTime_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("type" to "unreachable", "job" to "1", "last_seen" to "x")))
        .isNull()
  }

  @Test
  fun givenAnUnreachablePushWithNoLastSeenTime_whenRead_thenItHasNone() {
    assertThat(PushMessage.of(mapOf("type" to "unreachable", "job" to "1", "robot" to "r-1")))
        .isEqualTo(PushMessage.Unreachable("1", null, "r-1"))
  }

  @Test
  fun givenAReachablePushWithoutAClearEnded_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("type" to "reachable", "job" to "1"))).isNull()
    assertThat(PushMessage.of(mapOf("type" to "reachable", "job" to "1", "ended" to "yes")))
        .isNull()
  }

  @Test
  fun givenAMissingJob_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("type" to "error", "code" to "105"))).isNull()
  }

  @Test
  fun givenACodeThatIsNotANumber_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("type" to "error", "job" to "1", "code" to "x"))).isNull()
  }

  @Test
  fun givenAnyBlankField_whenTheConfigIsBuilt_thenPushIsOff() {
    assertThat(PushConfig.of("project", "app", "", "1")).isNull()
    assertThat(PushConfig.of("project", "app", "key", "1"))
        .isEqualTo(PushConfig("project", "app", "key", "1"))
  }
}
