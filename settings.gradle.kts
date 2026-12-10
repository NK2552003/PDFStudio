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
    maven { url = uri("https://jitpack.io") }
  }
}

rootProject.name = "PDF Tools"

include(":app")
include(":core:data")
include(":core:ui")
include(":core:pdf")
include(":core:convert")
include(":core:ocr")
include(":core:invoice")
include(":feature:home")
include(":feature:organize")
include(":feature:security")
include(":feature:edit")
include(":feature:optimize")
include(":feature:create")
include(":feature:invoices")
include(":feature:convert")
include(":feature:viewer")
include(":feature:viewcheck")
include(":feature:extras")
