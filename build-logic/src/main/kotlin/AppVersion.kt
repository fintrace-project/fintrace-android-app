private val SEMVER = Regex("""(\d+)\.(\d+)\.(\d+)(-[0-9A-Za-z.-]+)?""")
private const val STEP = 1_000

// Android compares this number alone. A pre-release shares its release's, which can then be installed over it.
internal fun versionCodeOf(version: String): Int {
    val match = requireNotNull(SEMVER.matchEntire(version)) { "appVersion '$version' is not MAJOR.MINOR.PATCH[-prerelease]" }
    val (major, minor, patch) = match.groupValues.subList(1, 4).map { it.toInt() }
    require(major < STEP && minor < STEP && patch < STEP) { "appVersion '$version' has a part above ${STEP - 1}" }
    return ((major * STEP + minor) * STEP + patch).also { require(it > 0) { "appVersion '$version' is zero" } }
}
