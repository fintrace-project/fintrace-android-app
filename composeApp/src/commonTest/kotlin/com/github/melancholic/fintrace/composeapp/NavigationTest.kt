package com.github.melancholic.fintrace.composeapp

import kotlin.test.Test
import kotlin.test.assertEquals

class NavigationTest {
    @Test
    fun `navigation starts at the overview`() {
        assertEquals(OverviewRoute, startRoute)
    }
}
