package com.velo.bumperapp.ui

import java.util.concurrent.CountDownLatch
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
    val finish = CountDownLatch(1)
    underTest.dispatch(
        EmptyCoroutineContext,
        Runnable {
          gate.pass(60_000)
          finish.await()
        },
    )
    while (!underTest.isIdleNow) Thread.onSpinWait()

    try {
      gate.open()

      assertThat(underTest.isIdleNow).isFalse()
    } finally {
      finish.countDown()
    }
    while (!underTest.isIdleNow) Thread.onSpinWait()
  }
}
