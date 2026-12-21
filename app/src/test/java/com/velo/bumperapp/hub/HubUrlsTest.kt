package com.velo.bumperapp.hub

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/** Which LAN addresses the app pairs with, and which public URLs it moves to. */
class HubUrlsTest {
  private val lan = "https://lan.example.test:30843"

  @Test
  fun givenAnHttpsNameWithAPort_whenCheckedAsALanAddress_thenItIsTaken() {
    assertThat(HubUrls.isLan(lan)).isTrue()
    assertThat(HubUrls.isLan(" $lan/ ")).isTrue()
  }

  @Test
  fun givenAnythingElse_whenCheckedAsALanAddress_thenItIsRefused() {
    val refused =
        listOf(
            "http://lan.example.test:30843",
            "https://10.0.0.5:30843",
            "https://[fd00::5]:30843",
            "https://user:secret@lan.example.test:30843",
            "https://lan.example.test:30843/lan/v1",
            "https://lan.example.test:30843?x=1",
            "https://lan.example.test:30843#x",
            "https://",
            "lan.example.test:30843",
            "https://lan example.test",
        )

    assertThat(refused).noneMatch(HubUrls::isLan)
  }

  @Test
  fun givenAnHttpsUrlUnderTheLanParentDomain_whenCheckedAsPublic_thenItIsTaken() {
    assertThat(HubUrls.isPublicOf("https://hub.example.test", lan)).isTrue()
    assertThat(HubUrls.isPublicOf("https://a.b.example.test/", lan)).isTrue()
    assertThat(HubUrls.isPublicOf("https://example.test", lan)).isTrue()
  }

  @Test
  fun givenHttpAnotherDomainOrUserInfo_whenCheckedAsPublic_thenItIsRefused() {
    val refused =
        listOf(
            "http://hub.example.test",
            "https://hub.example.other",
            "https://hubexample.test",
            "https://example.test.other",
            "https://user@hub.example.test",
            "https://hub.example.test@evil.other",
            "https://10.0.0.5",
            "not a url",
        )

    assertThat(refused).noneMatch { HubUrls.isPublicOf(it, lan) }
  }

  @Test
  fun givenNoUsableLanAddress_whenCheckedAsPublic_thenNothingIsTaken() {
    assertThat(HubUrls.isPublicOf("https://hub.example.test", null)).isFalse()
    assertThat(HubUrls.isPublicOf("https://hub.example.test", "http://lan.example.test")).isFalse()
    assertThat(HubUrls.isPublicOf("https://test", "https://lan.test")).isFalse()
  }
}
