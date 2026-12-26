package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class FirstPullTest {
    private fun of(sync: SyncState, status: WorkspaceStatus = WorkspaceStatus.ACTIVE) = firstPull(status, sync)

    private val pulling = SyncState.Activity.PULLING

    @Test
    fun `a pass under way shows, whatever ended the one before`() {
        assertEquals(FirstPull.PULLING, of(SyncState(pulling)))
        assertEquals(FirstPull.PULLING, of(SyncState(pulling, stopped = Stopped.Offline)))
        assertEquals(FirstPull.PULLING, of(SyncState(SyncState.Activity.SENDING, stopped = Stopped.Failed)))
    }

    @Test
    fun `before the first pass of a start it is about to run`() {
        assertEquals(FirstPull.PULLING, of(SyncState()))
    }

    @Test
    fun `a pass that did not finish says why`() {
        assertEquals(FirstPull.OFFLINE, of(SyncState(stopped = Stopped.Offline)))
        assertEquals(FirstPull.SIGN_IN_NEEDED, of(SyncState(stopped = Stopped.SignInNeeded)))
        assertEquals(FirstPull.FAILED, of(SyncState(stopped = Stopped.Unavailable(502))))
    }

    @Test
    fun `a pass that finished without it does not spin`() {
        assertEquals(FirstPull.NOT_FETCHED, of(SyncState(lastPassAt = Instant.fromEpochSeconds(1))))
    }

    @Test
    fun `a workspace being imported says so, also while asked again`() {
        val importing = WorkspaceStatus.IMPORTING

        assertEquals(FirstPull.IMPORTING, of(SyncState(lastPassAt = Instant.fromEpochSeconds(1)), importing))
        assertEquals(FirstPull.CHECKING_IMPORT, of(SyncState(pulling), importing))
    }
}
