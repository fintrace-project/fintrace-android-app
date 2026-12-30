plugins {
    id("fintrace.feature")
}

kotlin {
    sourceSets {
        // The charts under a finger and a screen reader. Here, not in androidApp, which sees nothing internal.
        getByName("androidHostTest").dependencies {
            implementation(libs.compose.ui.test)
            implementation(libs.robolectric)
        }
    }
}
