plugins {
    id("fintrace.kmp.compose")
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            binaryOption("bundleId", "com.github.melancholic.fintrace.ComposeApp")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:domain"))
            implementation(project(":core:api"))
            implementation(project(":core:data"))
            implementation(project(":core:auth"))
            implementation(project(":core:ui"))
            implementation(project(":feature:overview"))
            implementation(project(":feature:accounts"))
            implementation(project(":feature:feed"))
            implementation(project(":feature:forms"))
            implementation(project(":feature:manage"))
            implementation(project(":feature:statistics"))
            implementation(project(":feature:settings"))
            implementation(libs.navigation.compose)
            implementation(libs.koin.compose.viewmodel)
            implementation(libs.koin.core)
            implementation(libs.lifecycle.runtime.compose)
            implementation(libs.lifecycle.viewmodel.compose)
        }
        commonTest.dependencies {
            implementation(libs.kotlinx.coroutines.test)
        }
    }
}
