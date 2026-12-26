plugins {
    id("fintrace.android.application")
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.koin.core)

    debugImplementation(project(":core:domain"))
    debugImplementation(project(":core:fakes"))
    debugImplementation(project(":core:ui"))
    debugImplementation(project(":feature:accounts"))
    debugImplementation(project(":feature:feed"))
    debugImplementation(project(":feature:forms"))
    debugImplementation(project(":feature:manage"))
    debugImplementation(project(":feature:overview"))
    debugImplementation(project(":feature:settings"))
    debugImplementation(project(":feature:statistics"))
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.tooling.preview)
    debugImplementation(libs.compose.components.resources)

    testImplementation(libs.compose.ui.test)
    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
}

// The screen tests are the app's unit tests: named as the other modules' so that one command runs them all.
tasks.register("testAndroidHostTest") { dependsOn("testDebugUnitTest") }

// Robolectric reads the manifest and the resources of the debug app.
android { testOptions.unitTests.isIncludeAndroidResources = true }
