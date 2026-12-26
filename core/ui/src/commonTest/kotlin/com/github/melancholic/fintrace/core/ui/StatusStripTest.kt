package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class StatusStripTest {
    @Test
    fun `the strip leads where the trouble is fixed`() {
        mapOf(
            Stopped.SignInNeeded to StatusTarget.SIGN_IN,
            Stopped.AnotherUser to StatusTarget.SIGN_IN,
            Stopped.NoAccess(403) to StatusTarget.CONNECTION,
            Stopped.ClockAhead(12.minutes) to StatusTarget.CLOCK,
        ).forEach { (stopped, target) ->
            assertEquals(target, targetOf(SyncState(stopped = stopped, refused = 1)))
            assertTrue(isUrgent(SyncState(stopped = stopped)))
        }
    }

    @Test
    fun `a failure of the phone's own is an alarm that leads nowhere`() {
        val state = SyncState(stopped = Stopped.Failed)

        assertTrue(isUrgent(state))
        assertNull(targetOf(state))
    }

    @Test
    fun `what passes by itself is no alarm and leads only to refused writes`() {
        listOf(Stopped.Offline, Stopped.Unavailable(503), Stopped.Until(Instant.DISTANT_FUTURE), null).forEach { stopped ->
            val state = SyncState(stopped = stopped, waiting = 3)

            assertFalse(isUrgent(state))
            assertNull(targetOf(state))
            assertTrue(isUrgent(state.copy(refused = 1)))
            assertEquals(StatusTarget.REFUSED, targetOf(state.copy(refused = 1)))
        }
    }
}
