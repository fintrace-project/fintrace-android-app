import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.openapi.generator")
}

val contractPackage = "$modulePackage.contract"
val coreApiVersion = providers.gradleProperty("coreApiVersion").get()
val coreSpecOverride = providers.gradleProperty("coreSpec")
val downloadedCoreSpec = layout.buildDirectory.file("core-api/$coreApiVersion/openapi.json")
val generatedContract = layout.buildDirectory.dir("generated/fintrace-core")

val fetchCoreSpec = tasks.register("fetchCoreSpec") {
    description = "Downloads Core's OpenAPI spec for coreApiVersion."
    // Locals only: capturing the script object breaks the configuration cache.
    val url = "https://github.com/fintrace-project/fintrace-core/releases/download/v$coreApiVersion/openapi.json"
    val download = downloadedCoreSpec
    val override = coreSpecOverride
    onlyIf { !override.isPresent }
    inputs.property("url", url)
    outputs.file(download)
    doLast {
        val target = download.get().asFile.apply { parentFile.mkdirs() }
        val partial = target.resolveSibling("${target.name}.part")
        try {
            val connection = URI(url).toURL().openConnection()
            connection.connectTimeout = 10_000
            connection.readTimeout = 30_000
            connection.getInputStream().use { input -> partial.outputStream().use { input.copyTo(it) } }
            // A dropped connection ends the stream like a complete one.
            val declared = connection.contentLengthLong
            if (declared >= 0 && partial.length() != declared) {
                throw IOException("Got ${partial.length()} of $declared bytes")
            }
            Files.move(partial.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            throw GradleException("Cannot fetch $url. Use -PcoreSpec=<path> for an unreleased spec.", e)
        } finally {
            partial.delete()
        }
    }
}

openApiGenerate {
    generatorName = "kotlin"
    library.set("multiplatform")
    // A relative -PcoreSpec is resolved against the repository, where the build is run from.
    inputSpec = coreSpecOverride.map { isolated.rootProject.projectDirectory.file(it).asFile.path }
        .orElse(downloadedCoreSpec.map { it.asFile.path })
    outputDir = generatedContract.get().asFile.path
    cleanupOutput = true
    ignoreFileOverride.set(file(".openapi-generator-ignore").path)
    packageName = "$contractPackage.client"
    apiPackage = "$contractPackage.api"
    modelPackage = contractPackage
    generateApiDocumentation = false
    generateApiTests = false
    generateModelDocumentation = false
    generateModelTests = false
    typeMappings = mapOf(
        "number" to "Decimal",
        "decimal" to "Decimal",
        "DateTime" to "OffsetTimestamp",
        "date" to "LocalDate",
    )
    importMappings = mapOf(
        "Decimal" to "$modulePackage.Decimal",
        "OffsetTimestamp" to "$modulePackage.OffsetTimestamp",
        "LocalDate" to "kotlinx.datetime.LocalDate",
    )
    configOptions = mapOf(
        "dateLibrary" to "string",
        "enumPropertyNaming" to "UPPERCASE",
    )
}

val generate = tasks.named("openApiGenerate") {
    dependsOn(fetchCoreSpec)
    // The plugin takes it as a path, so an edited list would leave the task up to date.
    inputs.file(".openapi-generator-ignore")
}

// A release build looks for baseline profiles beside the generated sources.
tasks.matching { it.name == "prepareAndroidMainArtProfile" }.configureEach { dependsOn(generate) }

kotlin {
    sourceSets {
        commonMain {
            // Mapping the task provider makes every compilation, lint and IDE sync generate first.
            kotlin.srcDir(generate.map { generatedContract.get().dir("src/commonMain/kotlin") })
        }
        commonMain.dependencies {
            api(library("kotlinx-datetime"))
            api(library("kotlinx-serialization-json"))
            api(library("ktor-client-core"))
            implementation(library("ktor-client-content-negotiation"))
            implementation(library("ktor-client-logging"))
            implementation(library("ktor-serialization-kotlinx-json"))
        }
        commonTest.dependencies {
            implementation(library("kotlinx-coroutines-test"))
            implementation(library("ktor-client-mock"))
        }
    }
}
