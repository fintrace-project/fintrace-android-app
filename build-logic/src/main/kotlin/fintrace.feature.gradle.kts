plugins {
    id("fintrace.kmp.compose")
}

configurations.configureEach {
    dependencies.withType<ProjectDependency>().configureEach {
        require(path == project.path || !path.startsWith(":feature:")) {
            "${project.path} must not depend on $path: no feature depends on another feature"
        }
    }
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(project(":core:ui"))
        }
    }
}
