package com.velo.bumperapp.ui

import com.google.gson.JsonParser
import com.velo.bumperapp.hub.HubJson
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/** The hub's clean modes as the home screen names them, in English. */
@RunWith(AppTestRunner::class)
class LabelsTest {
  private val app = RuntimeEnvironment.getApplication()

  private fun shown(mode: String): String {
    val status = JsonParser.parseString("""{"clean":{"mode":"$mode"}}""").asJsonObject
    return Labels.cleanType(app, HubJson.status(status).cleanType!!)
  }

  @Test
  fun givenEachHubCleanMode_whenShown_thenItsName() {
    val underTest = listOf("auto", "rooms", "area", "spot").map { shown(it) }

    assertThat(underTest).containsExactly("Whole home", "Rooms", "Zone", "Spot")
  }
}
