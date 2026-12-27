plugins {
    id("fintrace.kmp.compose")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:domain"))
            implementation(libs.navigationevent.compose)
        }
    }
}
