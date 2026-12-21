buildscript {
  dependencies {
    classpath(libs.kotlin.gradle.plugin)
    classpath(libs.kotlin.compose.gradle.plugin)
  }
}

plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.spotless)
}

spotless {
  kotlin {
    target("app/src/**/*.kt")
    ktfmt(libs.versions.ktfmt.get())
  }
  kotlinGradle {
    target("*.gradle.kts", "app/*.gradle.kts")
    ktfmt(libs.versions.ktfmt.get())
  }
}
