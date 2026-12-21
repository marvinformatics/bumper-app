import groovy.json.JsonSlurper
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
  alias(libs.plugins.android.application)
  id("org.jetbrains.kotlin.android")
  id("org.jetbrains.kotlin.plugin.compose")
}

android {
  namespace = "com.velo.bumperapp"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.velo.bumperapp"
    minSdk = 26
    targetSdk = 36
    versionName = version.toString()
    versionCode = versionCodeOf(versionName!!)
    pushFieldsOf(googleServices, applicationId!!).forEach { (name, value) ->
      buildConfigField("String", name, "\"$value\"")
    }
  }

  signingConfigs {
    create("release") {
      storeFile = System.getenv("KEYSTORE_FILE")?.let(::file)
      storePassword = System.getenv("KEYSTORE_PASSWORD")
      keyAlias = System.getenv("KEY_ALIAS")
      keyPassword = System.getenv("KEY_PASSWORD")
      enableV3Signing = true
    }
  }

  buildTypes { release { signingConfig = signingConfigs.getByName("release") } }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    buildConfig = true
  }

  packaging { resources.excludes += "META-INF/{AL2.0,LGPL2.1}" }

  testOptions {
    unitTests.isIncludeAndroidResources = true
    unitTests.all { it.useJUnitPlatform() }
  }
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

val googleServices: File
  get() =
      providers.environmentVariable("BUMPER_GOOGLE_SERVICES").orNull?.let(::file)
          ?: file("google-services.json")

fun pushFieldsOf(config: File, packageName: String): Map<String, String> {
  if (!config.isFile) {
    return listOf("PUSH_PROJECT_ID", "PUSH_APP_ID", "PUSH_API_KEY", "PUSH_SENDER_ID")
        .associateWith {
          ""
        }
  }
  val json = JsonSlurper().parse(config) as Map<*, *>
  val project = json["project_info"] as Map<*, *>
  val client =
      (json["client"] as List<*>)
          .map { it as Map<*, *> }
          .firstOrNull {
            val info = it["client_info"] as Map<*, *>
            (info["android_client_info"] as Map<*, *>)["package_name"] == packageName
          } ?: throw GradleException("${config.name} has no Android app for $packageName")
  return mapOf(
          "PUSH_PROJECT_ID" to project["project_id"],
          "PUSH_APP_ID" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"],
          "PUSH_API_KEY" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"],
          "PUSH_SENDER_ID" to project["project_number"],
      )
      .mapValues { it.value.toString() }
}

fun versionCodeOf(version: String): Int {
  val parts =
      Regex("""(\d+)\.(\d+)\.(\d+)(-rc\.(\d+))?""").matchEntire(version)?.groupValues
          ?: throw GradleException("Version $version is not <major>.<minor>.<patch>[-rc.<n>]")
  val (major, minor, patch) = parts.subList(1, 4).map(String::toInt)
  val candidate = parts[5].toIntOrNull() ?: 99
  if (major > 2099 || minor > 99 || patch > 99 || (parts[5].isNotEmpty() && candidate !in 1..98)) {
    throw GradleException(
        "Version $version needs major up to 2099, minor and patch up to 99 and rc.1 to rc.98"
    )
  }
  return major * 1_000_000 + minor * 10_000 + patch * 100 + candidate
}

val releaseSigningVariables =
    listOf("KEYSTORE_FILE", "KEYSTORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")

tasks
    .matching { it.name == "packageRelease" }
    .configureEach {
      doFirst {
        val missing = releaseSigningVariables.filter { System.getenv(it).isNullOrEmpty() }
        if (missing.isNotEmpty()) {
          throw GradleException(
              "Release signing needs ${missing.joinToString()} in the environment; see docs/building.md"
          )
        }
      }
    }

val brainValidator by configurations.creating
val robolectricSdk by configurations.creating { isTransitive = false }

val robolectricSdkDir = layout.buildDirectory.dir("robolectric-sdk")
val syncRobolectricSdk by
    tasks.registering(Sync::class) {
      from(robolectricSdk)
      into(robolectricSdkDir)
    }

tasks.withType<Test>().configureEach {
  val classpath = brainValidator
  val root = rootDir
  val sdkDir = robolectricSdkDir
  inputs.files(classpath)
  inputs.files(syncRobolectricSdk)
  inputs.dir(root.resolve("brain"))
  inputs.dir(root.resolve("scripts"))
  jvmArgumentProviders += CommandLineArgumentProvider {
    listOf(
        "-Dbrain.validator.classpath=${classpath.asPath}",
        "-Drepo.root=$root",
        "-Drobolectric.dependency.dir=${sdkDir.get().asFile}",
    )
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
  implementation(libs.firebase.messaging)

  robolectricSdk(libs.robolectric.android.all)

  testImplementation(platform(libs.junit.bom))
  testImplementation(libs.junit.jupiter)
  testImplementation(libs.assertj)
  testImplementation(libs.coroutines.test)
  testImplementation(platform(libs.compose.bom))
  testImplementation(libs.compose.ui.test.junit4)
  testImplementation(libs.robolectric)
  testRuntimeOnly(libs.junit.launcher)
  testRuntimeOnly(libs.junit.vintage)
}
