import com.android.build.api.dsl.KotlinMultiplatformAndroidLibraryTarget
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.kotlin.multiplatform.library")
    id("fintrace.module.rules")
    id("fintrace.spotless")
}

kotlin {
    extensions.configure<KotlinMultiplatformAndroidLibraryTarget> {
        namespace = modulePackage
        compileSdk {
            version = release(version("compileSdk").toInt()) { minorApiLevel = version("compileSdkMinor").toInt() }
        }
        minSdk = version("minSdk").toInt()
        compilerOptions.jvmTarget = JvmTarget.JVM_17
        // Libraries read their own resources in a test too, as WorkManager does.
        withHostTest { isIncludeAndroidResources = true }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
