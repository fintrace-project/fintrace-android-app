package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class AddTargetTest {
    private val workspace = Workspace(
        WorkspaceId("w"),
        "Personal",
        WorkspaceStatus.ACTIVE,
        "EUR",
        pulledAt = Instant.fromEpochSeconds(0),
        gone = false,
        writable = true,
        firstWriteClosesImport = false,
    )

    private fun account(archived: Boolean) = Account(
        AccountId("a"),
        "Cash",
        "EUR",
        icon = null,
        archived,
        Balance(Amount(0), estimated = false, waiting = 0),
        touchedAt = null,
        pending = false,
    )

    @Test
    fun `an entry is added where there is an account for it`() {
        assertEquals(AddTarget.ENTRY, addTarget(workspace, listOf(account(archived = false))))
    }

    @Test
    fun `an account comes first where there is none to write on`() {
        assertEquals(AddTarget.ACCOUNT, addTarget(workspace, emptyList()))
        assertEquals(AddTarget.ACCOUNT, addTarget(workspace, listOf(account(archived = true))))
    }

    @Test
    fun `nothing is added before the first pull, to a read only workspace or to none`() {
        val accounts = listOf(account(archived = false))

        assertNull(addTarget(workspace.copy(pulledAt = null), accounts))
        assertNull(addTarget(workspace.copy(writable = false), accounts))
        assertNull(addTarget(null, accounts))
    }
}
