package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Category_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Workspace
import com.github.melancholic.fintrace.core.domain.OccurredAt

// Rows as a pull leaves them. Amounts are whole units here.

private const val UNIT = 10_000L

internal fun LocalDatabase.workspace(
    id: String,
    position: Long = 0,
    status: String = "ACTIVE",
    balancesDay: String? = "2027-02-03",
    gone: Long = 0,
    touchedAt: String? = null,
) = workspaceQueries.insertRow(
    Workspace(id, position, "Personal $id", status, "EUR", 1, touchedAt, 1, null, balancesDay, 7_000_000, gone),
)

internal fun LocalDatabase.account(
    id: String,
    name: String,
    balance: Long?,
    workspace: String = "w1"
) = accountRowQueries.insertRow(
    Account_row(0, id, workspace, name, "EUR", null, 0, balance?.times(UNIT), null, 0),
)

internal fun LocalDatabase.category(
    id: String,
    name: String,
    parent: String? = null,
    code: String? = null
) = categoryRowQueries.insertRow(Category_row(0, id, "w1", parent, name, "EXPENSE", code, null, 0, null, 0))

internal fun LocalDatabase.anchor(
    id: String,
    account: String,
    value: Long,
    at: String,
    difference: Long? = null
) {
    val time = OccurredAt.parse(at)
    anchorRowQueries.insertRow(
        Anchor_row(
            0, id, "w1", account, value * UNIT, difference?.times(UNIT), time.epochMicros,
            time.offset.totalSeconds.toLong(), time.day.toString(), 0, 0,
        ),
    )
}

internal fun LocalDatabase.entry(
    id: String,
    account: String,
    amount: Long,
    at: String,
    side: String = "NONE",
) {
    val time = OccurredAt.parse(at)
    entryRowQueries.insertRow(
        Entry_row(
            0, id, side, "w1", account, if (side == "NONE") "EXPENSE" else "TRANSFER",
            "groceries".takeIf { side == "NONE" }, amount * UNIT, time.epochMicros,
            time.offset.totalSeconds.toLong(), time.day.toString(), null,
            "1.000000".takeIf { side != "NONE" }, 0, 0,
        ),
    )
}

internal fun LocalDatabase.transfer(
    id: String,
    from: String,
    to: String,
    amount: Long,
    at: String
) {
    entry(id, from, -amount, at, side = "SOURCE")
    entry(id, to, amount, at, side = "TARGET")
}
