package com.velo.bumperapp.push

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Pushes the app can't read are dropped, and a build without config leaves push off. */
class PushMessageTest {
  @Test
  fun givenAnUnknownType_whenRead_thenIgnored() {
    assertThat(PushMessage.of(mapOf("type" to "warning", "job" to "1"))).isNull()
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
