plugins {
    id("fintrace.kmp.library")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:api"))
            implementation(project(":core:domain"))
            implementation(libs.koin.core)
        }
    }
}
