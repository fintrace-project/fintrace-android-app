import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalog
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType

// Precompiled script plugins get no type-safe `libs` accessor.
internal val Project.catalog: VersionCatalog
    get() = extensions.getByType<VersionCatalogsExtension>().named("libs")

internal fun Project.library(alias: String) = catalog.findLibrary(alias).get()

internal fun Project.version(alias: String): String = catalog.findVersion(alias).get().requiredVersion

internal val Project.modulePackage: String
    get() = "com.github.melancholic.fintrace" + path.replace(':', '.').lowercase()
