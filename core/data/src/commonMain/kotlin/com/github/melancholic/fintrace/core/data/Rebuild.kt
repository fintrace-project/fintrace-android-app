package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Balance_effect
import com.github.melancholic.fintrace.core.data.db.Category_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.Write

// Layer 1 from the queue: inside every transaction that changes the queue or layer 0.
internal fun LocalDatabase.rebuild(workspace: String) {
    accountRowQueries.deleteLayer(workspace, 1)
    categoryRowQueries.deleteLayer(workspace, 1)
    anchorRowQueries.deleteLayer(workspace, 1)
    entryRowQueries.deleteLayer(workspace, 1)
    balanceEffectQueries.deleteOfWorkspace(workspace)
    queuedWriteQueries.applicable(workspace).executeAsList().forEach { row ->
        val write = try {
            readWrite(row.format.toInt(), row.payload)
        } catch (e: UnreadableWrite) {
            // It stays in the queue, for a version that can read it.
            logFailure("queued write", e)
            return@forEach
        }
        LayerOne(this, workspace, row.seq, pending = if (row.state == "LANDED") 0 else 1).apply(write)
    }
}

// On opening the file: a newer app may read the queue otherwise, or have changed the tables.
internal fun LocalDatabase.rebuildAll() = queuedWriteQueries.workspaces().executeAsList().forEach(::rebuild)

// One write on what the screens show before it. A create of what is there, or a change of what is not, does nothing.
private class LayerOne(
    private val database: LocalDatabase,
    private val workspace: String,
    private val seq: Long,
    private val pending: Long,
) {
    fun apply(write: Write) = when (write) {
        is Write.CreateOperation -> create(write.id.value, operation(write.id.value, write.content))

        is Write.ReviseOperation -> revise(write.id.value, operation(write.id.value, write.content))

        is Write.CancelOperation -> cancel(write.id.value)

        is Write.CreateTransfer -> create(write.id.value, transfer(write.id.value, write.content))

        is Write.ReviseTransfer -> revise(write.id.value, transfer(write.id.value, write.content))

        is Write.CancelTransfer -> cancel(write.id.value)

        is Write.CreateAccount -> createAccount(write)

        is Write.ReviseAccount -> changeAccount(write.id) { it.copy(name = write.name, icon = write.icon) }

        is Write.ArchiveAccount -> changeAccount(write.id) { it.copy(archived = 1) }

        is Write.RestoreAccount -> changeAccount(write.id) { it.copy(archived = 0) }

        is Write.CreateCategory -> createCategory(write)

        is Write.ReviseCategory -> changeCategory(write.id.value) {
            with(write.content) { it.copy(parent_id = parentId.value, name = name, icon = icon) }
        }

        is Write.ArchiveCategory -> archiveCategory(write.id.value)

        is Write.RestoreCategory -> changeCategory(write.id.value) { it.copy(archived = 0) }

        is Write.RecordBalance -> record(write.id.value, write.accountId, write.value, write.at)

        is Write.DeleteBalance -> deleteBalance(write.id.value)
    }

    private fun shown(id: String) = database.entryRowQueries.rowsOf(id, ::Entry_row).executeAsList()

    private fun create(id: String, rows: List<Entry_row>) {
        if (shown(id).isEmpty()) put(rows, moving = rows)
    }

    private fun revise(id: String, rows: List<Entry_row>) {
        val before = shown(id)
        if (before.isNotEmpty()) put(rows, moving = before + rows)
    }

    private fun cancel(id: String) {
        val before = shown(id)
        put(before.map { it.copy(layer = 1, pending = pending, removed = 1) }, moving = before)
    }

    private fun put(rows: List<Entry_row>, moving: List<Entry_row>) {
        rows.forEach { database.entryRowQueries.putRow(it) }
        moves(moving.map { it.account_id })
    }

    private fun moves(accounts: List<String>) =
        accounts.distinct().forEach { database.balanceEffectQueries.insertRow(Balance_effect(seq, it)) }

    private fun operation(id: String, content: OperationContent) = listOf(
        entry(
            id,
            side = "NONE",
            content.accountId,
            kind = content.kind.name,
            category = content.categoryId.value,
            amount = if (content.kind == Kind.INCOME) content.amount.tenThousandths else -content.amount.tenThousandths,
            content.at,
            content.comment,
        ),
    )

    private fun transfer(id: String, content: TransferContent) = listOf(
        leg(id, "SOURCE", content.source.accountId, -content.source.amount.tenThousandths, content),
        leg(id, "TARGET", content.target.accountId, content.target.amount.tenThousandths, content),
    )

    private fun leg(
        id: String,
        side: String,
        account: AccountId,
        amount: Long,
        content: TransferContent
    ) = entry(id, side, account, kind = "TRANSFER", category = null, amount, content.at, content.comment)

    private fun entry(
        id: String,
        side: String,
        account: AccountId,
        kind: String,
        category: String?,
        amount: Long,
        at: OccurredAt,
        comment: String?,
    ) = Entry_row(
        layer = 1,
        id = id,
        side = side,
        workspace_id = workspace,
        account_id = account.value,
        kind = kind,
        category_id = category,
        amount = amount,
        occurred_at = at.epochMicros,
        offset_seconds = at.offset.totalSeconds.toLong(),
        local_day = at.day.toString(),
        comment = comment,
        rate = null,
        pending = pending,
        removed = 0,
    )

    private fun account(id: String) = database.accountRowQueries.byId(id, ::Account_row).executeAsOneOrNull()

    private fun createAccount(write: Write.CreateAccount) {
        if (account(write.id.value) != null) return
        database.accountRowQueries.putRow(
            Account_row(
                layer = 1,
                id = write.id.value,
                workspace_id = workspace,
                name = write.name,
                currency = write.currency,
                icon = write.icon,
                archived = 0,
                balance = null,
                touched_at = null,
                pending = pending,
            ),
        )
        // Under the account's id: Core gives this balance its own.
        write.initialBalance?.let { record(write.id.value, write.id, it.value, it.at) }
    }

    private fun changeAccount(id: AccountId, change: (Account_row) -> Account_row) {
        val before = account(id.value) ?: return
        database.accountRowQueries.putRow(change(before).copy(layer = 1, pending = pending))
    }

    private fun category(id: String) = database.categoryRowQueries.byId(id, ::Category_row).executeAsOneOrNull()

    private fun createCategory(write: Write.CreateCategory) {
        if (category(write.id.value) != null) return
        database.categoryRowQueries.putRow(
            Category_row(
                layer = 1,
                id = write.id.value,
                workspace_id = workspace,
                parent_id = write.content.parentId.value,
                name = write.content.name,
                kind = write.kind.name,
                system_code = null,
                icon = write.content.icon,
                archived = 0,
                touched_at = null,
                pending = pending,
            ),
        )
    }

    private fun changeCategory(id: String, change: (Category_row) -> Category_row) {
        val before = category(id) ?: return
        database.categoryRowQueries.putRow(change(before).copy(layer = 1, pending = pending))
    }

    // With everything under it, as Core does; a restore brings back the one alone.
    private fun archiveCategory(id: String) {
        val children = database.categoryRowQueries.ofWorkspace(workspace).executeAsList().groupBy({ it.parent_id }, { it.id })
        val left = ArrayDeque(listOf(id))
        val seen = mutableSetOf<String>()
        while (left.isNotEmpty()) {
            val next = left.removeFirst()
            if (!seen.add(next)) continue
            changeCategory(next) { it.copy(archived = 1) }
            left += children[next].orEmpty()
        }
    }

    private fun anchor(id: String) = database.anchorRowQueries.byId(id, ::Anchor_row).executeAsOneOrNull()

    private fun record(
        id: String,
        account: AccountId,
        value: Amount,
        at: OccurredAt
    ) {
        if (anchor(id) != null) return
        database.anchorRowQueries.putRow(
            Anchor_row(
                layer = 1,
                id = id,
                workspace_id = workspace,
                account_id = account.value,
                value_ = value.tenThousandths,
                difference = null,
                occurred_at = at.epochMicros,
                offset_seconds = at.offset.totalSeconds.toLong(),
                local_day = at.day.toString(),
                pending = pending,
                removed = 0,
            ),
        )
        moves(listOf(account.value))
    }

    private fun deleteBalance(id: String) {
        val before = anchor(id) ?: return
        database.anchorRowQueries.putRow(before.copy(layer = 1, pending = pending, removed = 1))
        moves(listOf(before.account_id))
    }
}
