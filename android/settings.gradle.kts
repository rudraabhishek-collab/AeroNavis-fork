pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    plugins {
        id("com.android.application") version "9.0.0"
        id("com.android.library") version "9.0.0"
        id("org.jetbrains.kotlin.plugin.compose") version "2.2.10"
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AeroNavis"
include(":app")
include(":core:maps:renderer")
include(":core:maps:router")
include(":core:sensors")
include(":core:fusion")
include(":core:navigation")
include(":core:storage:transfer")
include(":core:storage:regions")
include(":core:storage:history")
include(":core:maps:search")
include(":core:voice")
include(":feature:region-manager")
include(":feature:preview")
include(":feature:diagnostics")
include(":feature:driving")
include(":feature:summary")
include(":feature:voice-search")
include(":trip-coordinator-tests")
project(":trip-coordinator-tests").projectDir = file("app/trip/coordinator")
