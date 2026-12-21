pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("(androidx|com\\.android|com\\.google\\.testing\\.platform)(\\..*)?")
      }
    }
    mavenCentral()
    gradlePluginPortal { content { excludeGroupByRegex("org\\.jetbrains\\.kotlin.*") } }
  }
  resolutionStrategy {
    eachPlugin {
      val module =
          when (requested.id.id) {
            "org.jetbrains.kotlin.android" -> "kotlin-gradle-plugin"
            "org.jetbrains.kotlin.plugin.compose" -> "compose-compiler-gradle-plugin"
            else -> null
          }
      if (module != null) useModule("org.jetbrains.kotlin:$module:${requested.version}")
    }
  }
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    google {
      content {
        includeGroupByRegex("(androidx|com\\.android|com\\.google\\.testing\\.platform)(\\..*)?")
      }
    }
    mavenCentral()
  }
}

rootProject.name = "bumper-app"

include(":app")
