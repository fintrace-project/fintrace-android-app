import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

plugins {
    id("com.diffplug.spotless")
}

// The explicit path makes .editorconfig a task input: otherwise a daemon keeps formatting by stale rules.
val editorConfig = isolated.rootProject.projectDirectory.file(".editorconfig").asFile

if (project != rootProject) {
    spotless {
        kotlin {
            target("src/**/*.kt")
            ktlint(version("ktlint")).setEditorConfigPath(editorConfig)
        }
        kotlinGradle {
            target("*.gradle.kts")
            ktlint(version("ktlint")).setEditorConfigPath(editorConfig)
        }
    }
}

// A local build formats, so what gets committed is formatted; CI only checks, or unformatted code would pass.
if (System.getenv("CI") == null) {
    tasks.withType<KotlinCompilationTask<*>>().configureEach {
        dependsOn(tasks.named("spotlessApply"))
    }
}
