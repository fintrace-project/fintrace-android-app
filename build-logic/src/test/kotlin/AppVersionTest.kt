import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AppVersionTest {
    @Test
    fun `a later release has a higher code, a pre-release its release's`() {
        val versions = listOf("0.0.1", "0.1.2", "0.1.10", "0.2.0", "1.0.0", "12.3.4")

        val codes = versions.map(::versionCodeOf)

        assertEquals(codes.sorted().distinct(), codes)
        assertEquals(1_002, codes[1])
        assertEquals(codes[3], versionCodeOf("0.2.0-rc.1"))
    }

    @Test
    fun `anything else is refused`() {
        listOf("", "v0.1.2", "0.1", "0.1.2.3", "0.1000.0", "0.0.0").forEach {
            assertFailsWith<IllegalArgumentException>(it) { versionCodeOf(it) }
        }
    }
}
