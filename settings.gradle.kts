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
}

dependencyResolutionManagement {
  repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
  repositories {
    google {
      content {
        includeGroupByRegex(
            "(androidx|com\\.android|com\\.google\\.(testing\\.platform|firebase|android\\.(gms|datatransport)))(\\..*)?"
        )
      }
    }
    mavenCentral()
  }
}

rootProject.name = "bumper-app"

include(":app")
