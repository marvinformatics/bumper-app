package com.velo.bumperapp.ui

import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The app's real Compose tree against a fake Bumper, driven by the system Back dispatcher. */
class BackNavigationTest : AppTest() {
  override val robot = FakeBumper { name, data ->
    when (name) {
      "getCleanInfo_V2" -> FakeBumper.ok("""{"state":"idle"}""")
      "getMapSubSet" if data.get("type").asString == "ar" ->
          FakeBumper.ok("""{"value":"-$FAR,-$FAR;$FAR,-$FAR;$FAR,$FAR;-$FAR,$FAR"}""")
      else ->
          FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
              ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
    }
  }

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
    try {
      waitUntil { session.state.value.map != null }
    } catch (e: ComposeTimeoutException) {
      val s = session.state.value
      val sent = robot.commands.map { it.get("cmdName").asString }
      throw AssertionError(
          "no map: device=${s.device?.did} connecting=${s.connecting} loading=${s.mapLoading} " +
              "empty=${s.mapEmpty} error=${s.mapError} sent=$sent",
          e,
      )
    }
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

  private companion object {
    const val FAR = 100_000
  }
}
