plugins {
    id("fintrace.kmp.compose")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:domain"))
            implementation(libs.navigationevent.compose)
        }
        // The platform's own number formats, on the phone's side of the host tests.
        getByName("androidHostTest").dependencies {
            implementation(libs.robolectric)
        }
    }
}
