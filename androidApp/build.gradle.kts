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
}
