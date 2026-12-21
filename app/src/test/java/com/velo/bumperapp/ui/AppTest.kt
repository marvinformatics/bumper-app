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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The app's real Compose tree in a Robolectric activity, with a real [Session] talking to [robot],
 * started on Home with a saved server and robot. The robot's calls run on [work], which Compose's
 * test rule waits for, so a test settles instead of polling against a clock.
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

  private class SavedStore : SessionStore {
    override var server: Server? = Server("http://bumper.test")
    override var deviceId: String? = FakeBumper.DEVICE.did

    override fun roomNames(mid: String) = emptyMap<String, String>()

    override fun renameRoom(mid: String, mssid: String, name: String) {}
  }

  protected lateinit var session: Session
  protected lateinit var activity: ComponentActivity

  @Before
  fun showHome() {
    compose.registerIdlingResource(work)
    session =
        Session(
            scope = scope,
            io = work,
            store = SavedStore(),
            devices = { listOf(FakeBumper.DEVICE) },
            robotFor = { server, device ->
              Robot(robot.client(server), device, io = work, compute = work)
            },
            render = { map ->
              map.grid.frame()?.let { MapUi(map, it, ImageBitmap(it.width, it.height)) }
            },
        )
    session.start()
    activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    activity.setContent { App(session) }
    assertShown(R.string.home_clean_all)
  }

  /** Stops the session and settles, so no answer or queued frame outlives the test. */
  @After
  fun stopSession() {
    scope.cancel()
    settle()
    assertThat(scope.coroutineContext.job.isCompleted).isTrue()
    compose.unregisterIdlingResource(work)
    work.shutdown()
  }

  /** Waits until the robot's calls, the main looper and Compose are all idle at once. */
  protected fun settle() {
    do {
      compose.waitForIdle()
    } while (!shadowOf(Looper.getMainLooper()).isIdle || !work.isIdleNow)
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
