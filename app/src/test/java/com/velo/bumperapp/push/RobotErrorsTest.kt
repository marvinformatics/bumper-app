package com.velo.bumperapp.push

import android.content.Context
import android.content.res.Configuration
import com.velo.bumperapp.model.Device
import com.velo.bumperapp.ui.AppTestRunner
import java.util.Locale
import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/** Error names per robot kind: the ECOVACS table, the ROIDMI spec's faults, and "Error N" else. */
@RunWith(AppTestRunner::class)
class RobotErrorsTest {
  private val app = RuntimeEnvironment.getApplication()

  private fun Context.speaking(tag: String): Context =
      createConfigurationContext(
          Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(tag)) }
      )

  @Test
  fun givenARoidmiSideBrushFault_whenNamed_thenSaysSo() {
    assertThat(RobotErrors.of(app, 10, Device.ROIDMI)).isEqualTo("Side brush stuck")
  }

  @Test
  fun givenRoidmiFaultsTheSpecsDisplayTextsName_whenNamed_thenTheNameFollowsThem() {
    assertThat(RobotErrors.of(app, 2, Device.ROIDMI)).isEqualTo("Low battery, shutting down")
    assertThat(RobotErrors.of(app, 4, Device.ROIDMI)).isEqualTo("Bumper stuck")
    assertThat(RobotErrors.of(app, 19, Device.ROIDMI)).isEqualTo("Water low")
    assertThat(RobotErrors.of(app, 25, Device.ROIDMI)).isEqualTo("Water pump open circuit")
    assertThat(RobotErrors.of(app.speaking("pt-BR"), 14, Device.ROIDMI))
        .isEqualTo("Sem reservatório")
  }

  @Test
  fun givenAnEcovacsCode_whenNamed_thenItsOwnTableStillAnswers() {
    assertThat(RobotErrors.of(app, 102, Device.ECOVACS))
        .isEqualTo("The robot is hung up on something")
  }

  @Test
  fun givenEachRobotsCode_whenNamedForTheOtherRobot_thenItIsOnlyTheNumber() {
    assertThat(RobotErrors.of(app, 10, Device.ECOVACS)).isEqualTo("Error 10")
    assertThat(RobotErrors.of(app, 102, Device.ROIDMI)).isEqualTo("Error 102")
  }

  @Test
  fun givenACodeOutsideTheRoidmiSpec_whenNamed_thenItIsOnlyTheNumber() {
    listOf(0, 26).forEach {
      assertThat(RobotErrors.of(app, it, Device.ROIDMI)).isEqualTo("Error $it")
    }
  }

  @Test
  fun givenAnUnknownKind_whenNamed_thenItIsOnlyTheNumber() {
    assertThat(RobotErrors.of(app, 10, "vacuum-x")).isEqualTo("Error 10")
  }

  @Test
  fun givenEveryNamedRoidmiFault_whenNamedInEachLanguage_thenEachHasItsOwnName() {
    val english = app.speaking("en")
    val portuguese = app.speaking("pt-BR")

    assertThat(RobotErrors.named(Device.ROIDMI)).isEqualTo((1..25).toSet())
    RobotErrors.named(Device.ROIDMI).forEach {
      val en = RobotErrors.of(english, it, Device.ROIDMI)
      val pt = RobotErrors.of(portuguese, it, Device.ROIDMI)
      assertThat(en).describedAs("code $it").isNotEqualTo("Error $it")
      assertThat(pt).describedAs("code $it").isNotEqualTo("Erro $it").isNotEqualTo(en)
      assertThat(en.length).describedAs("code $it").isLessThanOrEqualTo(MAX_LENGTH)
      assertThat(pt.length).describedAs("code $it").isLessThanOrEqualTo(MAX_LENGTH)
    }
  }

  private companion object {
    const val MAX_LENGTH = 26
  }
}
