package com.github.melancholic.fintrace.core.ui

import androidx.compose.material3.contentColorFor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Above the light theme's best, a white card on its tint: 1.16. A glare on a dark screen eats more of it.
private const val DARK_CARD = 1.2f

class AccentTest {
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    // The pairs come from the web's accentOf().
    @Test
    fun `an id has the web's colour`() {
        mapOf(
            "01940000-0000-7000-8000-000000000001" to 0xFF733F00,
            "0194d2c4-9a1e-7c55-b0f3-6f2f3f6f9d10" to 0xFF04517B,
            "0194d2c4-9a1e-7c55-b0f3-6f2f3f6f9d11" to 0xFF733F00,
            "" to 0xFF3966CF,
        ).forEach { (id, expected) -> assertEquals(Color(expected), accentOf(id).light.strong, id) }
    }

    @Test
    fun `an accent is readable on its tint and under its text`() {
        assertEquals(32, ACCENTS.size)
        ACCENTS.forEach {
            assertTrue(contrast(it.light.strong, it.light.tint) >= 4.5f)
            assertTrue(contrast(it.dark.strong, it.dark.tint) >= 6.1f)
            listOf(lightScheme(it.light), darkScheme(it.dark)).forEach { scheme ->
                assertTrue(contrast(scheme.onPrimary, scheme.primary) >= 4.5f)
                assertTrue(contrast(scheme.onSurfaceVariant, scheme.background) >= 4.5f)
                // Material finds a text's colour by its fill's value, so two roles of one value can swap their texts.
                assertEquals(scheme.onSurface, scheme.contentColorFor(scheme.surface))
                assertEquals(scheme.onBackground, scheme.contentColorFor(scheme.background))
            }
        }
    }

    @Test
    fun `a dark card stands out from the page, and a fill on it from the card`() {
        ACCENTS.map { darkScheme(it.dark) }.plus(darkScheme(null)).forEach { scheme ->
            assertTrue(contrast(scheme.surface, scheme.background) >= DARK_CARD)
            assertTrue(contrast(scheme.surfaceVariant, scheme.surface) >= DARK_CARD)
            listOf(scheme.surface, scheme.surfaceVariant).forEach { fill ->
                assertTrue(contrast(scheme.onSurface, fill) >= 4.5f)
                assertTrue(contrast(scheme.onSurfaceVariant, fill) >= 4.5f)
            }
            assertTrue(contrast(scheme.primary, scheme.surface) >= 4.5f)
            assertTrue(contrast(scheme.primary, scheme.secondaryContainer) >= 4.5f)
        }
    }

    @Test
    fun `the meanings are readable on a card and on their own fills`() {
        listOf(LightColors to lightScheme(null), DarkColors to darkScheme(null)).forEach { (colors, scheme) ->
            listOf(
                colors.positive to scheme.surface,
                colors.positive to colors.income.soft,
                colors.negative to scheme.surface,
                colors.negative to colors.expense.soft,
                colors.onWarningSoft to colors.warningSoft,
                scheme.error to scheme.surface,
                scheme.onErrorContainer to scheme.errorContainer,
            ).forEach { (text, fill) -> assertTrue(contrast(text, fill) >= 4.5f, "$text on $fill") }
        }
    }
}
