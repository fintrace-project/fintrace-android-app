// What a module may name in its build file.
internal class ModuleRule(
    val main: Set<String>,
    val tests: Set<String> = emptySet(),
    val debug: Set<String> = emptySet()
)

private val CORE = setOf(":core:domain", ":core:api", ":core:data", ":core:auth", ":core:ui")
private val FEATURES =
    listOf("overview", "accounts", "feed", "forms", "manage", "statistics", "settings").map { ":feature:$it" }.toSet()

private val FEATURE_RULE = ModuleRule(main = setOf(":core:domain", ":core:ui"), tests = setOf(":core:fakes"))

private val RULES =
    mapOf(
        ":core:domain" to ModuleRule(main = emptySet()),
        ":core:api" to ModuleRule(main = emptySet()),
        ":core:data" to ModuleRule(main = setOf(":core:domain", ":core:api")),
        ":core:auth" to ModuleRule(main = setOf(":core:domain", ":core:api")),
        ":core:ui" to ModuleRule(main = setOf(":core:domain")),
        ":core:fakes" to ModuleRule(main = setOf(":core:domain")),
        ":composeApp" to ModuleRule(main = CORE + FEATURES),
        ":androidApp" to
            ModuleRule(main = setOf(":composeApp"), debug = setOf(":core:domain", ":core:ui", ":core:fakes") + FEATURES),
    )

// Null when the dependency is allowed.
internal fun refusedDependency(
    from: String,
    configuration: String,
    to: String
): String? {
    if (from == to) return null
    val rule = RULES[from] ?: FEATURE_RULE.takeIf { from in FEATURES } ?: return "$from has no rule in ModuleRules.kt"
    val allowed =
        when {
            configuration.contains("test", ignoreCase = true) -> rule.main + rule.tests
            configuration.startsWith("debug") -> rule.main + rule.debug
            else -> rule.main
        }
    return if (to in allowed) null else "$from must not depend on $to in $configuration: it may use ${allowed.sorted()}"
}
