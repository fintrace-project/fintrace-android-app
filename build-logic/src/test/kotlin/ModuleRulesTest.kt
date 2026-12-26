import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.testfixtures.ProjectBuilder
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ModuleRulesTest {
    private fun dependency(
        from: String,
        configuration: String,
        to: String,
    ) {
        val root = ProjectBuilder.builder().build()
        val module = root.module(from)
        val target = root.module(to)
        module.pluginManager.apply("fintrace.module.rules")
        module.configurations.create(configuration)
        module.dependencies.add(configuration, module.dependencies.project(mapOf("path" to target.path)))
    }

    private fun Project.module(path: String) = path.removePrefix(":").split(":").fold(this) { parent, name ->
        parent.childProjects[name] ?: ProjectBuilder.builder().withName(name).withParent(parent).build()
    }

    @Test
    fun `a feature that reaches the client, the database or the tokens fails the build`() {
        listOf(":core:api", ":core:data", ":core:auth").forEach { to ->
            listOf("commonMainImplementation", "androidMainApi", "commonTestImplementation").forEach { configuration ->
                val failure = assertFailsWith<Exception> { dependency(":feature:accounts", configuration, to) }

                val cause = generateSequence<Throwable>(failure) { it.cause }.last { it is GradleException }
                assertContains(cause.message.orEmpty(), ":feature:accounts must not depend on $to")
            }
        }
    }

    @Test
    fun `a feature uses the interfaces and the shared components`() {
        dependency(":feature:accounts", "commonMainImplementation", ":core:domain")
        dependency(":feature:accounts", "commonMainImplementation", ":core:ui")
    }

    @Test
    fun `no feature depends on another`() {
        assertNotNull(refusedDependency(":feature:accounts", "commonMainImplementation", ":feature:feed"))
    }

    @Test
    fun `the fakes reach tests and the debug build alone`() {
        assertNull(refusedDependency(":feature:feed", "commonTestImplementation", ":core:fakes"))
        assertNull(refusedDependency(":androidApp", "debugImplementation", ":core:fakes"))
        listOf(":feature:feed", ":composeApp", ":core:ui").forEach {
            assertNotNull(refusedDependency(it, "commonMainImplementation", ":core:fakes"), it)
        }
        listOf("implementation", "releaseImplementation").forEach {
            assertNotNull(refusedDependency(":androidApp", it, ":core:fakes"), it)
        }
    }

    @Test
    fun `a module without a rule is refused`() {
        assertEquals(
            ":feature:unknown has no rule in ModuleRules.kt",
            refusedDependency(":feature:unknown", "commonMainImplementation", ":core:ui"),
        )
    }
}
