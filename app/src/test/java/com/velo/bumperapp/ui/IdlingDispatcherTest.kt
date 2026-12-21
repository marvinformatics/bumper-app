package com.velo.bumperapp.ui

import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Runnable
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

class IdlingDispatcherTest {
  private val underTest = IdlingDispatcher()

  @AfterEach
  fun shutdown() {
    underTest.shutdown()
  }

  @Test
  fun givenABlockHeldAtTheGate_whenTheGateOpens_thenTheDispatcherIsBusyBeforeTheBlockResumes() {
    val gate = underTest.Gate()
    underTest.dispatch(EmptyCoroutineContext, Runnable { gate.pass(60_000) })
    while (!underTest.isIdleNow) Thread.onSpinWait()

    gate.open()

    assertThat(underTest.isIdleNow).isFalse()
  }
}
