plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("fintrace.module.rules")
    id("fintrace.spotless")
}

val appVersion = providers.gradleProperty("appVersion").getOrElse("0.0.1")

// Set by the release workflow; without them the release build is unsigned.
val keystore = providers.environmentVariable("RELEASE_KEYSTORE").orNull
val keystorePassword = providers.environmentVariable("RELEASE_KEYSTORE_PASSWORD").orNull

android {
    namespace = "com.github.melancholic.fintrace"
    compileSdk {
        version = release(version("compileSdk").toInt()) { minorApiLevel = version("compileSdkMinor").toInt() }
    }
    defaultConfig {
        applicationId = "com.github.melancholic.fintrace"
        minSdk = version("minSdk").toInt()
        targetSdk = version("targetSdk").toInt()
        versionCode = versionCodeOf(appVersion)
        versionName = appVersion
    }
    if (keystore != null) {
        val release = signingConfigs.create("release") {
            storeFile = file(keystore)
            storePassword = keystorePassword
            keyAlias = "fintrace"
            keyPassword = keystorePassword
        }
        buildTypes.getByName("release") { signingConfig = release }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkDependencies = true
    }
}
