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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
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
 * started on Home with a saved server and robot.
 */
@RunWith(AppTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
abstract class AppTest {
  @get:Rule val compose = createEmptyComposeRule()

  protected abstract val robot: FakeBumper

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
    session =
        Session(
            scope = scope,
            io = Dispatchers.IO,
            store = SavedStore(),
            devices = { listOf(FakeBumper.DEVICE) },
            robotFor = { server, device -> Robot(robot.client(server), device) },
            render = { map ->
              map.grid.frame()?.let { MapUi(map, it, ImageBitmap(it.width, it.height)) }
            },
        )
    session.start()
    activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
    activity.setContent { App(session) }
    waitFor(R.string.home_clean_all)
  }

  /**
   * Stops the session, then lets Compose finish what the session's last answers started. Compose's
   * main dispatcher outlives the test; work it still has queued when Robolectric resets the main
   * looper leaves it waiting for good, and the next test in this JVM never recomposes.
   */
  @After
  fun stopSession() {
    scope.cancel()
    compose.waitForIdle()
  }

  protected fun text(@StringRes id: Int) = compose.onNodeWithText(activity.getString(id))

  protected fun waitFor(@StringRes id: Int) = waitFor(activity.getString(id))

  protected fun waitFor(text: String) = waitUntil {
    compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
  }

  protected fun waitUntil(condition: () -> Boolean) =
      compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
      }

  private companion object {
    const val TIMEOUT_MS = 5_000L
  }
}
