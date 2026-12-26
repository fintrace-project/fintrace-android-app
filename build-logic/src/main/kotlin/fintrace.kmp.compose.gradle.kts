import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.compose.ComposeExtension
import org.jetbrains.compose.resources.ResourcesExtension

plugins {
    id("fintrace.kmp.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin {
    extensions.configure<KotlinMultiplatformAndroidLibraryTarget> {
        // Off by default in this Android plugin, and Compose resources then never reach the APK.
        androidResources.enable = true
    }

    sourceSets {
        commonMain.dependencies {
            implementation(library("compose-runtime"))
            implementation(library("compose-foundation"))
            implementation(library("compose-material3"))
            implementation(library("compose-components-resources"))
        }
    }
}

extensions.configure<ComposeExtension> {
    extensions.configure<ResourcesExtension> {
        packageOfResClass = "$modulePackage.resources"
    }
}
