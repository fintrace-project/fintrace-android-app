package com.github.melancholic.fintrace.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NameProblemTest {
    @Test
    fun `an ordinary name is taken`() {
        listOf("Travel card", "Café №2", "Pets 🐶", "a".repeat(60), "🐶".repeat(60)).forEach {
            assertNull(nameProblem(it), it)
        }
    }

    @Test
    fun `nothing is no name`() {
        assertEquals(NameProblem.REQUIRED, nameProblem(""))
        assertEquals(NameProblem.REQUIRED, nameProblem("   "))
    }

    @Test
    fun `sixty characters is the most`() {
        assertEquals(NameProblem.TOO_LONG, nameProblem("a".repeat(61)))
        assertEquals(NameProblem.TOO_LONG, nameProblem("🐶".repeat(61)))
    }

    @Test
    fun `what cannot be seen is refused`() {
        listOf("a\tb", "a\nb", "a\u00a0b", "a\u200db", "\u0301a", " a").forEach {
            assertEquals(NameProblem.CHARACTERS, nameProblem(it), it)
        }
    }
}
