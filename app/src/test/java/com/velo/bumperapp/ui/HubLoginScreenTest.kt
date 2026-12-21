package com.velo.bumperapp.ui

import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.hub.FakeHub
import com.velo.bumperapp.model.HubLink
import com.velo.bumperapp.robot.Network
import com.velo.bumperapp.robot.Remote
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The LAN login is used once: the password field empties and the login leaves the state. */
class HubLoginScreenTest : AppTest() {
  override val robot = FakeBumper { _, _ -> error("the robots are reached through the hub") }

  private val hub = FakeHub()

  override fun store() =
      MemoryStore(hub = HubLink("https://hub.example.test", "token"), deviceId = FakeHub.ROIDMI)
          .apply { lanUrl = "https://lan.example.test:30843" }

  override fun remote(store: MemoryStore): Remote =
      Network(store, hub = hub, lan = hub, io = work, compute = work)

  private fun field(@StringRes label: Int): SemanticsNodeInteraction =
      compose.onNode(hasSetTextAction() and hasText(activity.getString(label)))

  private fun SemanticsNodeInteraction.typed() =
      fetchSemanticsNode().config[SemanticsProperties.EditableText].text

  private fun logIn() {
    field(R.string.pairing_user).performScrollTo().performTextInput("user")
    field(R.string.pairing_password).performScrollTo().performTextInput("secret")
    settle()
  }

  @Test
  fun givenTheLanLogin_whenPaired_thenThePasswordFieldIsEmptied() {
    compose.runOnUiThread { session.editConnection(true) }
    assertShown(R.string.pairing_pair)
    logIn()
    assertThat(field(R.string.pairing_password).typed()).isNotEmpty()

    text(R.string.pairing_pair).performScrollTo().performClick()
    settle()

    assertThat(hub.calls).contains("POST /lan/v1/pair")
    assertThat(field(R.string.pairing_password).typed()).isEmpty()
  }

  @Test
  fun givenALanAddressThatIsNotAnHttpsName_whenTyped_thenPairingIsOff() {
    compose.runOnUiThread { session.editConnection(true) }
    assertShown(R.string.pairing_pair)
    logIn()
    text(R.string.pairing_pair).assertIsEnabled()

    listOf(
            "https://10.0.0.5:30843",
            "https://user@lan.example.test:30843",
            "https://lan.example.test:30843/lan",
            "http://lan.example.test:30843",
        )
        .forEach { url ->
          field(R.string.pairing_url).performScrollTo().performTextReplacement(url)
          settle()

          text(R.string.pairing_pair).assertIsNotEnabled()
          text(R.string.pairing_invalid_url).assertExists()
        }
  }

  @Test
  fun givenThePhonesListed_whenSettingsIsLeft_thenTheLoginIsDropped() {
    compose.onNodeWithText(activity.getString(R.string.tab_settings)).performClick()
    assertShown(R.string.phones_title)
    logIn()
    text(R.string.phones_list).performScrollTo().performClick()
    settle()
    assertThat(session.state.value.phones?.login?.password).isEqualTo("secret")

    compose.onNodeWithText(activity.getString(R.string.tab_home)).performClick()
    settle()

    assertThat(session.state.value.phones).isNull()
  }
}
