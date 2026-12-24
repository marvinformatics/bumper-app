package com.velo.bumperapp.ui

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import com.velo.bumperapp.BuildConfig
import com.velo.bumperapp.R
import com.velo.bumperapp.bumper.FakeBumper
import com.velo.bumperapp.model.Server
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test

/** The App section at the bottom of Settings, straight through a Bumper server with a login. */
class AppSectionTest : AppTest() {
  override val robot = FakeBumper { name, data ->
    FakeBumper.map(name, data)?.let { FakeBumper.ok(it) }
        ?: (200 to """{"ret":"fail","debug":"unsupported"}""")
  }

  override fun store() =
      MemoryStore(
          Server("http://user-1:secret-1@bumper.test:8007", "user-1", "secret-1"),
          FakeBumper.DEVICE.did,
      )

  @Test
  fun givenABumperLogin_whenSettingsIsShown_thenTheVersionAndOnlyTheServersHostAreShown() {
    text(R.string.tab_settings).performClick()

    assertShown(R.string.settings_app)
    assertShown(R.string.settings_version)
    assertShown(BuildConfig.VERSION_NAME)
    assertShown(R.string.settings_via_bumper)
    assertShown("bumper.test")
    listOf("user-1", "secret-1", "8007", "http").forEach { hidden ->
      assertThat(compose.onAllNodes(hasText(hidden, substring = true)).fetchSemanticsNodes())
          .describedAs(hidden)
          .isEmpty()
    }
  }
}
