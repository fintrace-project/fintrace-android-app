package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlin.test.Test
import kotlin.test.assertEquals

private val HOME = WorkspaceId("home")

class AfterSwitchTest {
    private val after = AfterSwitch()

    @Test
    fun `pages of the workspace switched to take what was to be shown, once`() {
        after.show(HOME, listOf("list", "form"))

        assertEquals(emptyList(), after.take(WorkspaceId("other")))
        assertEquals(listOf<Any>("list", "form"), after.take(HOME))
        assertEquals(emptyList(), after.take(HOME))
    }

    // Signed out before the switch was through.
    @Test
    fun `with no workspace open nothing stays to be shown`() {
        after.show(HOME, listOf("list"))

        after.take(null)

        assertEquals(emptyList(), after.take(HOME))
    }
}
