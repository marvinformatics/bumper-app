pluginManagement {
  repositories {
    google()
    exclusiveContent {
      forRepository { mavenCentral() }
      filter { includeGroupByRegex("org\\.jetbrains\\.kotlin.*") }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    google()
    mavenCentral()
  }
}

rootProject.name = "bumper-app"

include(":app")
