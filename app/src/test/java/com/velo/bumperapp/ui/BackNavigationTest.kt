package com.velo.bumperapp.ui

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.bumper.Robot
import com.velo.bumperapp.model.Server
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import org.assertj.core.api.Assertions.assertThat
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app's real Compose tree against a fake Bumper, driven by the system Back dispatcher. */
@RunWith(AppTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w411dp-h891dp")
class BackNavigationTest {
  @get:Rule val compose = createEmptyComposeRule()

  private val scope =
      CoroutineScope(SupervisorJob() + Handler(Looper.getMainLooper()).asCoroutineDispatcher())

  private val robot = FakeBumper { name, data ->
    when (name) {
      "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      "getMapSubSet" if data.get("type").asString == "ar" ->
          FakeBumper.ok("""{"value":"-$FAR,-$FAR;$FAR,-$FAR;$FAR,$FAR;-$FAR,$FAR"}""")
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

  private class SavedStore : SessionStore {
    override var server: Server? = Server("http://bumper.test")
    override var deviceId: String? = FakeBumper.DEVICE.did

    override fun roomNames(mid: String) = emptyMap<String, String>()

    override fun renameRoom(mid: String, mssid: String, name: String) {}
  }

  private lateinit var session: Session
  private lateinit var activity: ComponentActivity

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

  @After fun stopSession() = scope.cancel()

  @Test
  fun givenTheMapTab_whenBack_thenHome() {
    openMap()

    back()

    waitFor(R.string.home_clean_all)
  }

  @Test
  fun givenARectangleInZoneMode_whenBack_thenItIsClearedAndBackAgainReturnsToRooms() {
    openMap()
    text(R.string.map_mode_zone).performClick()
    drag(R.string.map_hint_zone, R.string.map_clean_zone)
    text(R.string.map_clean_zone).assertIsEnabled()

    back()

    text(R.string.map_clean_zone).assertIsNotEnabled()
    text(R.string.map_hint_zone).assertIsDisplayed()

    back()

    text(R.string.map_hint_rooms).assertIsDisplayed()
  }

  @Test
  fun givenARoomSelection_whenBackInZoneMode_thenRoomsModeKeepsTheSelection() {
    openMap()
    tapRoom()
    text(R.string.map_mode_zone).performClick()

    back()

    text(R.string.map_hint_rooms).assertIsDisplayed()
    compose.onNodeWithText(activity.getString(R.string.map_clean_selected, 1)).assertIsEnabled()
  }

  @Test
  fun givenARoomSelection_whenBack_thenItIsClearedOnTheMap() {
    openMap()
    tapRoom()

    back()

    compose.onNodeWithText(activity.getString(R.string.map_clean_selected, 0)).assertIsNotEnabled()
    text(R.string.map_hint_rooms).assertIsDisplayed()
  }

  @Test
  fun givenTheConnectionEditOpenedFromTheMap_whenBack_thenMapAndBackAgainHome() {
    openMap()
    compose
        .onNodeWithContentDescription(activity.getString(R.string.connection_change))
        .performClick()
    text(R.string.cancel).assertIsDisplayed()

    back()

    text(R.string.map_reload).assertIsDisplayed()

    back()

    waitFor(R.string.home_clean_all)
  }

  @Test
  fun givenTheConnectionEditOpensBeforeTheNextFrame_whenBack_thenTheEditIsCancelled() {
    openMap()

    compose.runOnUiThread {
      session.editConnection(true)
      activity.onBackPressedDispatcher.onBackPressed()
    }
    compose.waitForIdle()

    text(R.string.map_reload).assertIsDisplayed()
  }

  @Test
  fun givenHome_whenBack_thenTheActivityFinishes() {
    back()

    assertThat(activity.isFinishing).isTrue()
  }

  private fun openMap() {
    text(R.string.tab_map).performClick()
    waitUntil { session.state.value.map != null }
  }

  private fun drag(@StringRes hint: Int, @StringRes action: Int) {
    val top = text(hint).fetchSemanticsNode().boundsInRoot.bottom
    val bottom = text(action).fetchSemanticsNode().boundsInRoot.top
    compose.onRoot().performTouchInput {
      val middle = Offset(centerX, (top + bottom) / 2)
      swipe(middle - Offset(40f, 40f), middle + Offset(40f, 40f), 300)
    }
  }

  private fun tapRoom() {
    val top = text(R.string.map_hint_rooms).fetchSemanticsNode().boundsInRoot.bottom
    val action = activity.getString(R.string.map_clean_selected, 0)
    val bottom = compose.onNodeWithText(action).fetchSemanticsNode().boundsInRoot.top
    compose.onRoot().performTouchInput { click(Offset(centerX, (top + bottom) / 2)) }
    compose.onNodeWithText(activity.getString(R.string.map_clean_selected, 1)).assertIsEnabled()
  }

  private fun back() {
    compose.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
    compose.waitForIdle()
  }

  private fun text(@StringRes id: Int) = compose.onNodeWithText(activity.getString(id))

  private fun waitFor(@StringRes id: Int) = waitUntil {
    compose.onAllNodes(hasText(activity.getString(id))).fetchSemanticsNodes().isNotEmpty()
  }

  private fun waitUntil(condition: () -> Boolean) =
      compose.waitUntil(TIMEOUT_MS) {
        shadowOf(Looper.getMainLooper()).idle()
        condition()
      }

  private companion object {
    const val TIMEOUT_MS = 5_000L
    const val FAR = 100_000
  }
}
