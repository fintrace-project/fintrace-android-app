package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.OperationContent
import com.github.melancholic.fintrace.core.domain.Outbox
import com.github.melancholic.fintrace.core.domain.RefusedWrite
import com.github.melancholic.fintrace.core.domain.TransferContent
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.Write
import com.github.melancholic.fintrace.core.domain.WriteId
import kotlinx.coroutines.flow.Flow
import kotlin.time.Clock
import kotlin.time.Instant

// As Core refuses a write into a workspace it is importing into.
internal class Importing : IllegalStateException("An import into the workspace is under way")

internal class LocalOutbox(
    private val store: LocalStore,
    private val time: Clock = Clock.System,
    private val queued: () -> Unit = {},
) : Outbox {
    override suspend fun submit(workspace: WorkspaceId, write: Write) {
        change {
            refuseWhileImporting(workspace.value)
            enqueue(workspace.value, write)
            rebuild(workspace.value)
        }
        send()
    }

    override fun refused(): Flow<List<RefusedWrite>> = store.watch(emptyList()) { refusedWrites(time.now()) }

    override suspend fun refused(id: WriteId): RefusedWrite? = store.current()?.read { refusedWrites(time.now()).find { it.id == id } }

    override suspend fun correct(id: WriteId, write: Write) = settle(id) { row, waiting ->
        refuseWhileImporting(row.workspace_id)
        require(write.stored().entityId == row.entity_id) { "Another thing's write" }
        val corrected = row.write().with(write)
        sendAgain(row, corrected)
        waiting.forEach { sendAgain(it, it.write()) }
    }

    override suspend fun resend(id: WriteId) = settle(id) { row, waiting ->
        refuseWhileImporting(row.workspace_id)
        (listOf(row) + waiting).forEach { sendAgain(it, it.write()) }
    }

    override suspend fun discard(id: WriteId) = settle(id) { row, waiting ->
        (waiting + row).forEach { queuedWriteQueries.deleteBySeq(it.seq) }
    }

    // Does nothing to a write that is no longer refused.
    private suspend fun settle(id: WriteId, action: LocalDatabase.(Queued_write, List<Queued_write>) -> Unit) = change {
        val row = queuedWriteQueries.bySeq(id.seq).executeAsOneOrNull()?.takeIf { it.state == REFUSED } ?: return@change
        action(row, waitingFor(row, refusedRows()).map { it.row })
        rebuild(row.workspace_id)
    }.also { send() }

    private fun LocalDatabase.refuseWhileImporting(workspace: String) {
        if (workspace in blocked(time.now())) throw Importing()
    }

    // The write is saved whatever becomes of this.
    private fun send() = try {
        queued()
    } catch (e: Exception) {
        logFailure("send", e)
    }

    private suspend fun change(block: LocalDatabase.() -> Unit) = (store.current() ?: throw Erased()).write(block)

    private fun LocalDatabase.enqueue(workspace: String, write: Write) {
        val stored = write.stored()
        val queued = queuedWriteQueries.ofEntity(stored.entityId).executeAsList()
        when {
            write.isRemoval -> remove(workspace, write, queued)
            stored.type.endsWith(REVISE) -> change(workspace, write, queued)
            write.isCreate && isKnown(stored.entityId, queued) -> saveAgain(workspace, write, queued)
            else -> append(workspace, write)
        }
    }

    // A form saved again after the app was killed: its entry is there already.
    private fun LocalDatabase.isKnown(id: String, queued: List<Queued_write>) = queued.isNotEmpty() ||
        entryRowQueries.rowsOf(id).executeAsList().isNotEmpty() ||
        accountRowQueries.byId(id).executeAsOneOrNull() != null ||
        categoryRowQueries.byId(id).executeAsOneOrNull() != null ||
        anchorRowQueries.byId(id).executeAsOneOrNull() != null

    private fun LocalDatabase.saveAgain(
        workspace: String,
        write: Write,
        queued: List<Queued_write>
    ) {
        val type = write.stored().type
        val unsent = queued.find { it.isCreate && it.isUnsent }
        val change = write.asChange
        when {
            unsent?.type == type -> {
                queued.filter { it.isRevise }.forEach { queuedWriteQueries.deleteBySeq(it.seq) }
                sendAgain(checkNotNull(unsent), write)
            }

            // An expense turned into a transfer, or back.
            unsent != null -> {
                queued.forEach { queuedWriteQueries.deleteBySeq(it.seq) }
                append(workspace, write)
            }

            change != null && !isOther(write, queued) -> {
                change(workspace, change, queued)
            }

            else -> {
                require(queued.any { it.type == type && it.write() == write }) { "Made already, and not changed by $type" }
            }
        }
    }

    private fun LocalDatabase.isOther(write: Write, queued: List<Queued_write>): Boolean {
        val stored = write.stored()
        val side = entryRowQueries.rowsOf(stored.entityId).executeAsList().firstOrNull()?.side
        return queued.any { it.thing != stored.type.thing } || (side != null && (side == "NONE") != (write is Write.CreateOperation))
    }

    private fun LocalDatabase.sendAgain(row: Queued_write, write: Write) {
        val named = namesOf(row.write(), row.entity_id) + namesOf(write, row.entity_id)
        setContent(row, write)
        queuedWriteQueries.sendAgain(row.seq)
        if (write.isOfEntry || write is Write.RecordBalance) putInOrder(row.seq, write, named)
    }

    // An entry or a recorded balance goes behind the create or restore of what it names, and stays before a later
    // archive of it; an account's balances go by their time, which is the order Core takes them in. The queue is
    // only added to, so what has to move is appended again. What is being sent stays where it is.
    private fun LocalDatabase.putInOrder(
        seq: Long,
        write: Write,
        named: Set<String>
    ) {
        val row = queuedWriteQueries.bySeq(seq).executeAsOne()
        val queue = queuedWriteQueries.applicable(row.workspace_id).executeAsList().filter { it.state != LANDED }
        val balance = write as? Write.RecordBalance
        fun balanceAt(other: Queued_write) = balance?.let {
            (other.write() as? Write.RecordBalance)?.takeIf { one -> one.accountId == it.accountId }?.at?.epochMicros
        }
        val group = if (balance == null) {
            listOf(row)
        } else {
            queue.filter { it.state == WAITING && balanceAt(it) != null }.sortedWith(compareBy({ balanceAt(it) }, { it.seq }))
        }
        val moving = group.mapTo(mutableSetOf()) { it.seq }
        val rest = queue.filterNot { it.seq in moving }

        // Deleting makes an older balance the newest, which Core asks of the next one.
        fun deletes(other: Queued_write) = balance != null && (other.write() as? Write.DeleteBalance)?.accountId == balance.accountId

        fun follows(other: Queued_write) =
            deletes(other) || (other.entity_id in named && (other.isCreate || other.type.endsWith(RESTORE))) ||
                (balance != null && balanceAt(other)?.let { it <= balance.at.epochMicros } == true)

        fun precedes(other: Queued_write) = (other.entity_id in named && other.type.endsWith(ARCHIVE)) ||
            (balance != null && balanceAt(other)?.let { it > balance.at.epochMicros } == true)

        val least = rest.indexOfLast(::follows) + 1
        val here = rest.count { it.seq < group.maxOf(Queued_write::seq) }
        val most = (least..<rest.size).firstOrNull { precedes(rest[it]) } ?: rest.size
        val order = rest.toMutableList().apply { addAll(maxOf(here, least).coerceAtMost(most), group) }
        // Those already in place keep their number; the rest are appended behind them.
        var kept = 1
        while (kept < order.size && order[kept].seq > order[kept - 1].seq) kept++
        val behind = order.drop(kept)
        if (behind.any { it.state != WAITING }) return
        behind.forEach { moveToEnd(it) }
    }

    private fun LocalDatabase.moveToEnd(row: Queued_write) {
        val write = row.write()
        queuedWriteQueries.deleteBySeq(row.seq)
        append(row.workspace_id, write, row.made_at)
    }

    private fun LocalDatabase.change(
        workspace: String,
        write: Write,
        queued: List<Queued_write>
    ) {
        val refused = queued.filter { it.state == REFUSED }
        refused.find { it.isCreate }?.let {
            // Listed once, with the newest content.
            setContent(it, it.write().with(write))
            return
        }
        // This write holds the full state: an older one resent later would undo it.
        refused.filter { it.isRevise }.forEach { queuedWriteQueries.deleteBySeq(it.seq) }
        val last = queued.lastOrNull { it.state != REFUSED }
        if (last != null && last.state == WAITING && (last.isCreate || last.isRevise) && !comesBeforeAccountOrCategory(last)) {
            setContent(last, last.write().with(write))
        } else {
            append(workspace, write)
        }
    }

    private fun LocalDatabase.remove(
        workspace: String,
        write: Write,
        queued: List<Queued_write>
    ) {
        val (unsent, sent) = queued.filter { it.thing == write.stored().type.thing }.partition { it.isUnsent }
        unsent.forEach { queuedWriteQueries.deleteBySeq(it.seq) }
        if (unsent.any { it.isCreate } || sent.any { it.type == write.stored().type }) return
        append(workspace, write)
    }

    private fun LocalDatabase.comesBeforeAccountOrCategory(row: Queued_write) =
        queuedWriteQueries.laterAccountOrCategory(row.seq, row.workspace_id).executeAsOne()

    private fun LocalDatabase.append(
        workspace: String,
        write: Write,
        madeAt: Long = now()
    ) = with(write.stored()) {
        queuedWriteQueries.append(workspace, type, entityId, format.toLong(), payload, madeAt)
        Unit
    }

    private fun now() = time.now().let { it.epochSeconds * 1_000_000 + it.nanosecondsOfSecond / 1_000 }

    private fun LocalDatabase.setContent(row: Queued_write, write: Write) = with(write.stored()) {
        queuedWriteQueries.setContent(format.toLong(), payload, row.seq)
        Unit
    }
}

private const val WAITING = "WAITING"
private const val REFUSED = "REFUSED"
private const val LANDED = "LANDED"
private const val REVISE = ".revise"
private const val RESTORE = ".restore"
private const val ARCHIVE = ".archive"

internal val Queued_write.isCreate get() = type.endsWith(".create") || type == "balance.record"
private val Queued_write.isUnsent get() = state == WAITING || state == REFUSED
internal val Queued_write.isRevise get() = type.endsWith(REVISE)
internal val Queued_write.isRemoval get() = type.endsWith(".cancel") || type == "balance.delete"
internal val Queued_write.thing get() = type.thing
private val String.thing get() = substringBefore('.')

internal fun Queued_write.write() = readWrite(format.toInt(), payload)

private val Write.isRemoval get() = this is Write.CancelOperation || this is Write.CancelTransfer || this is Write.DeleteBalance

private val Write.isOfEntry
    get() = this is Write.CreateOperation || this is Write.ReviseOperation ||
        this is Write.CreateTransfer || this is Write.ReviseTransfer

internal val Write.asChange: Write?
    get() = when (this) {
        is Write.CreateOperation -> Write.ReviseOperation(id, content)
        is Write.CreateTransfer -> Write.ReviseTransfer(id, content)
        is Write.CreateAccount -> Write.ReviseAccount(id, name, icon)
        is Write.CreateCategory -> Write.ReviseCategory(id, content)
        else -> null
    }

private val Write.isCreate get() = asChange != null || this is Write.RecordBalance

// The unsent write with the later content: a create stays one.
internal fun Write.with(later: Write): Write = when {
    this::class == later::class -> later
    this is Write.CreateOperation && later is Write.ReviseOperation -> copy(content = later.content)
    this is Write.CreateTransfer && later is Write.ReviseTransfer -> copy(content = later.content)
    this is Write.CreateAccount && later is Write.ReviseAccount -> copy(name = later.name, icon = later.icon)
    this is Write.CreateCategory && later is Write.ReviseCategory -> copy(content = later.content)
    else -> throw IllegalArgumentException("${later::class.simpleName} does not change ${this::class.simpleName}")
}

private class RefusedRow(
    val row: Queued_write,
    val write: Write,
) {
    // The accounts and the categories it cannot do without.
    val names: Set<String> = namesOf(write, row.entity_id)
}

private fun namesOf(write: Write, entityId: String): Set<String> = when (write) {
    is Write.CreateOperation -> write.content.names
    is Write.ReviseOperation -> write.content.names
    is Write.CreateTransfer -> write.content.names
    is Write.ReviseTransfer -> write.content.names
    is Write.CreateCategory -> setOf(write.content.parentId.value)
    is Write.ReviseCategory -> setOf(entityId, write.content.parentId.value)
    is Write.RecordBalance -> setOf(write.accountId.value)
    is Write.DeleteBalance -> setOf(write.accountId.value)
    is Write.CreateAccount -> emptySet()
    else -> setOf(entityId)
}

private val OperationContent.names get() = setOf(accountId.value, categoryId.value)
private val TransferContent.names get() = setOf(source.accountId.value, target.accountId.value)

// Without those this version cannot read: they are kept, and counted.
private fun LocalDatabase.refusedRows(): List<RefusedRow> = queuedWriteQueries.refusedWrites().executeAsList().mapNotNull {
    try {
        RefusedRow(it, it.write())
    } catch (e: UnreadableWrite) {
        logFailure("refused write", e)
        null
    }
}

// Those a refused create holds back, one through another.
private fun waitingFor(row: Queued_write, refused: List<RefusedRow>): List<RefusedRow> {
    if (!row.isCreate) return emptyList()
    val made = mutableSetOf(row.entity_id)
    return refused.filter { it.row.seq > row.seq }.filter { later ->
        later.names.any { it in made }.also { if (it && later.row.isCreate) made += later.row.entity_id }
    }
}

private fun LocalDatabase.refusedWrites(now: Instant): List<RefusedWrite> {
    val refused = refusedRows()
    val workspaces = allWorkspaces(now).associateBy { it.id.value }
    return refused.mapNotNull { one ->
        val row = one.row
        RefusedWrite(
            id = WriteId(row.seq),
            workspace = workspaces[row.workspace_id] ?: return@mapNotNull null,
            write = one.write,
            madeAt = instant(row.made_at),
            refusal = readRefusal(row.refusal),
            waitsFor = refused.find {
                it.row.isCreate && it.row.seq < row.seq && it.row.entity_id in one.names
            }?.let { WriteId(it.row.seq) },
            waiting = waitingFor(row, refused).size,
        )
    }
}
