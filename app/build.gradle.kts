import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.android)
  alias(libs.plugins.kotlin.compose)
}

android {
  namespace = "com.velo.bumperapp"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.velo.bumperapp"
    minSdk = 26
    targetSdk = 36
    versionCode = 1
    versionName = "0.1.0"
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures { compose = true }

  packaging { resources.excludes += "META-INF/{AL2.0,LGPL2.1}" }

  testOptions { unitTests.all { it.useJUnitPlatform() } }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

val brainValidator by configurations.creating

tasks.withType<Test>().configureEach {
  val classpath = brainValidator
  val root = rootDir
  inputs.files(classpath)
  inputs.dir(root.resolve("brain"))
  inputs.dir(root.resolve("scripts"))
  jvmArgumentProviders += CommandLineArgumentProvider {
    listOf("-Dbrain.validator.classpath=${classpath.asPath}", "-Drepo.root=$root")
  }
}

tasks.register("resolveDependencies") {
  description = "Downloads every dependency of this project, so CI can fill its cache once."
  val resolvable = configurations.filter { it.isCanBeResolved }
  doLast {
    resolvable.forEach { configuration ->
      configuration.incoming
          .artifactView { componentFilter { it is ModuleComponentIdentifier } }
          .files
          .files
    }
  }
}

dependencies {
  brainValidator(libs.kotlin.compiler)
  brainValidator(libs.kotlin.scripting.compiler)
  brainValidator(libs.kotlin.main.kts)

  implementation(platform(libs.compose.bom))
  implementation(libs.compose.material3)
  implementation(libs.compose.icons)
  implementation(libs.compose.ui)
  implementation(libs.activity.compose)
  implementation(libs.lifecycle.runtime.compose)
  implementation(libs.lifecycle.viewmodel.compose)
  implementation(libs.coroutines.android)
  implementation(libs.feign.core)
  implementation(libs.feign.gson)
  implementation(libs.xz)

  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testImplementation(libs.assertj)
  testImplementation(libs.coroutines.test)
  testRuntimeOnly(libs.junit.launcher)
}
