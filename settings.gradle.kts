rootProject.name = "fintrace-android-app"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        google()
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

include(":androidApp", ":composeApp")
include(":core:api", ":core:data", ":core:auth", ":core:ui")
include(
    ":feature:overview",
    ":feature:accounts",
    ":feature:feed",
    ":feature:forms",
    ":feature:manage",
    ":feature:statistics",
    ":feature:settings",
)
