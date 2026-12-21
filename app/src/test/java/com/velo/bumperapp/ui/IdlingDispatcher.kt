package com.velo.bumperapp.ui

import androidx.compose.ui.test.IdlingResource
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/** Runs blocks on a thread pool, and is idle for Compose's test rule only while none is running. */
class IdlingDispatcher : CoroutineDispatcher(), IdlingResource {
  private val running = AtomicInteger()
  private val pool = Executors.newCachedThreadPool()

  override val isIdleNow: Boolean
    get() = running.get() == 0

  override fun dispatch(context: CoroutineContext, block: Runnable) {
    running.incrementAndGet()
    pool.execute {
      try {
        block.run()
      } finally {
        running.decrementAndGet()
      }
    }
  }

  /** Runs [wait] on the calling block without counting it as running, so a test can hold it. */
  fun <T> parked(wait: () -> T): T {
    running.decrementAndGet()
    try {
      return wait()
    } finally {
      running.incrementAndGet()
    }
  }

  fun shutdown() {
    pool.shutdownNow()
  }

  override fun getDiagnosticMessageIfBusy() = "$running blocks running on the robot's dispatcher"
}
