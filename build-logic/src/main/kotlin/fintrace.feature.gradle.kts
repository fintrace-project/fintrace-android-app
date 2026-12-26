plugins {
    id("fintrace.kmp.compose")
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:domain"))
            implementation(project(":core:ui"))
            implementation(library("lifecycle-runtime-compose"))
            implementation(library("lifecycle-viewmodel-compose"))
            implementation(library("koin-compose-viewmodel"))
        }
        commonTest.dependencies {
            implementation(project(":core:fakes"))
            implementation(library("kotlinx-coroutines-test"))
        }
    }
}
