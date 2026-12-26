plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("fintrace.module.rules")
    id("fintrace.spotless")
}

android {
    namespace = "com.github.melancholic.fintrace"
    compileSdk {
        version = release(version("compileSdk").toInt()) { minorApiLevel = version("compileSdkMinor").toInt() }
    }
    defaultConfig {
        applicationId = "com.github.melancholic.fintrace"
        minSdk = version("minSdk").toInt()
        targetSdk = version("targetSdk").toInt()
        versionCode = 1
        versionName = "0.0.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkDependencies = true
    }
}
