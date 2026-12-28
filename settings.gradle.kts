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
    google()
    mavenCentral()
    ivy {
      name = "AndroidLibXrayLiteReleases"
      url = uri("https://github.com/2dust/AndroidLibXrayLite/releases/download")
      patternLayout {
        artifact("[revision]/[artifact].[ext]")
      }
      metadataSources {
        artifact()
      }
      content {
        includeGroup("com.github.2dust")
      }
    }
  }
}

rootProject.name = "VortexVPN"

include(":app")
