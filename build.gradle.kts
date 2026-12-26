plugins {
    id("fintrace.spotless")
}

// The included build has no spotless of its own.
spotless {
    kotlin {
        target("build-logic/src/**/*.kt")
        ktlint(libs.versions.ktlint.get()).setEditorConfigPath(file(".editorconfig"))
    }
    kotlinGradle {
        target("*.gradle.kts", "build-logic/*.gradle.kts", "build-logic/src/**/*.gradle.kts")
        ktlint(libs.versions.ktlint.get()).setEditorConfigPath(file(".editorconfig"))
    }
}
