plugins {
    `kotlin-dsl`
}

dependencies {
    implementation(libs.gradle.android)
    implementation(libs.gradle.compose)
    implementation(libs.gradle.compose.compiler)
    implementation(libs.gradle.kotlin)
    implementation(libs.gradle.kotlin.serialization)
    implementation(libs.gradle.openapi.generator)
    implementation(libs.gradle.spotless)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
}
