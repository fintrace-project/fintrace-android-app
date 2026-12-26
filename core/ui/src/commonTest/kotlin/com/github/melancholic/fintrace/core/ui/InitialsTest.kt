package com.github.melancholic.fintrace.core.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class InitialsTest {
    @Test
    fun `up to two letters stand for a name`() {
        mapOf(
            "Card" to "CA",
            "Cash at home" to "CA",
            "  savings (old)" to "SO",
            "X" to "X",
            "2nd card" to "2C",
            "Наличные" to "НА",
            "€ & $" to "€",
            "😀 Card" to "😀C",
            "" to "",
        ).forEach { (name, expected) -> assertEquals(expected, initials(name), name) }
    }
}
