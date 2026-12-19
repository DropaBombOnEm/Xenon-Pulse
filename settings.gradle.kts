pluginManagement {
  repositories {
    google {
      content {
        includeGroupByRegex("com\\.android.*")
        includeGroupByRegex("com\\.google.*")
        includeGroupByRegex("androidx.*")
      }
    }
    mavenCentral()
    gradlePluginPortal()
  }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

dependencyResolutionManagement {
  repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
  repositories {
    // Discord's Social SDK ships as a flat AAR, so it needs its own repository.
    flatDir { dirs(file("vendor/discord_social_sdk/lib/android")) }
    google()
    mavenCentral()
  }
}

rootProject.name = "Xenon Pulse"

include(":app")
include(":media_asset_pack")
