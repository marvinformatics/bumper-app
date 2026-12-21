package com.velo.bumperapp.ui

import androidx.compose.ui.test.IdlingResource
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable

/** Runs blocks on a thread pool, and is idle for Compose's test rule only while none is running. */
class IdlingDispatcher : CoroutineDispatcher(), IdlingResource {
  private val running = AtomicInteger()
  private val pool = Executors.newCachedThreadPool()

  override val isIdleNow: Boolean
    get() =
        running.get().let { count ->
          check(count >= 0) { "$count blocks running on the robot's dispatcher" }
          count == 0
        }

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

  /**
   * Holds blocks until [open]. A held block doesn't count as running, and counts again from the
   * moment [open] is called, before it wakes, so the dispatcher never looks idle while it resumes.
   */
  inner class Gate {
    private val lock = ReentrantLock()
    private val opening = lock.newCondition()
    private var opened = false
    private var held = 0

    fun pass(timeoutMillis: Long) {
      lock.withLock {
        if (opened) return
        held++
        running.decrementAndGet()
        var left = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        try {
          while (!opened && left > 0) left = opening.awaitNanos(left)
        } finally {
          if (!opened) {
            held--
            running.incrementAndGet()
          }
        }
      }
    }

    fun open() {
      lock.withLock {
        if (opened) return
        opened = true
        running.addAndGet(held)
        held = 0
        opening.signalAll()
      }
    }
  }

  fun shutdown() {
    pool.shutdownNow()
  }

  override fun getDiagnosticMessageIfBusy() = "$running blocks running on the robot's dispatcher"
}
