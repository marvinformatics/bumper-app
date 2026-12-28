package com.velo.bumperapp.ui

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.model.Server
import com.velo.bumperapp.robot.Remote
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's real Compose tree in a Robolectric activity, with a real [Session] talking to [robot],
 * or to what [remote] gives, started on Home with the saved robot of [store]. The robot's calls run
 * on [work], which Compose's test rule waits for, so a test settles instead of polling against a
 * clock.
 */
@RunWith(AppTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
abstract class AppTest {
  @get:Rule val compose = createEmptyComposeRule()

  protected abstract val robot: FakeBumper

  protected val work = IdlingDispatcher()

  private val scope =
      CoroutineScope(SupervisorJob() + Handler(Looper.getMainLooper()).asCoroutineDispatcher())

  protected lateinit var session: Session
  protected lateinit var activity: ComponentActivity
  private var controller: ActivityController<ComponentActivity>? = null

  protected fun newActivity() {
    controller?.pause()?.stop()?.destroy()
    val next = Robolectric.buildActivity(ComponentActivity::class.java).setup()
    controller = next
    activity = next.get()
  }

  protected fun leaveAndReturn() {
    controller?.pause()?.stop()?.start()?.resume()
  }

  protected open fun store() = MemoryStore(Server("http://bumper.test"), FakeBumper.DEVICE.did)

  protected open fun remote(store: MemoryStore): Remote =
      BumperRemote({ listOf(FakeBumper.DEVICE) }, store) { server, device ->
        Robot(robot.client(server), device, io = work, compute = work)
      }

  protected fun newSession(): Session {
    val store = store()
    return Session(
        scope = scope,
        io = work,
        store = store,
        remote = remote(store),
        render = { map ->
          map.grid.frame()?.let { MapUi(map, it, ImageBitmap(it.width, it.height)) }
        },
    )
  }

  @Before
  fun showHome() {
    compose.registerIdlingResource(work)
    session = newSession()
    session.start()
    newActivity()
    activity.setContent { App(session) }
    assertShown(R.string.home_clean_all)
  }

  /** Stops the session and settles, so no answer or queued frame outlives the test. */
  @After
  fun stopSession() {
    try {
      scope.cancel()
      settle()
      assertThat(scope.coroutineContext.job.isCompleted).isTrue()
    } finally {
      compose.unregisterIdlingResource(work)
      work.shutdown()
    }
  }

  protected fun settle() {
    do {
      compose.waitForIdle()
    } while (!work.isIdleNow || !shadowOf(Looper.getMainLooper()).isIdle)
  }

  protected fun text(@StringRes id: Int) = compose.onNodeWithText(activity.getString(id))

  protected fun assertShown(@StringRes id: Int) = assertShown(activity.getString(id))

  protected fun assertShown(text: String) {
    settle()
    assertThat(compose.onAllNodes(hasText(text)).fetchSemanticsNodes())
        .withFailMessage("\"%s\" not shown once settled", text)
        .isNotEmpty()
  }
}
