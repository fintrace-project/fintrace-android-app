package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.Problem
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Queued_write
import com.github.melancholic.fintrace.core.domain.OccurredAt
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Write
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

private val CLOCK_TOLERANCE = 5.minutes

internal interface CoreCalls {
    suspend fun <T> send(request: suspend CoreClient.() -> T): T
}

// Sends the queue in order, one write at a time (contracts 5.3). What is thrown leaves the write to be sent again.
internal class Replay(
    private val file: LocalFile,
    private val calls: CoreCalls,
    private val time: Clock,
    private val phoneAhead: () -> Duration,
) {
    // Why it stopped before the end of the queue; null when nothing is left to send.
    suspend fun run(sending: () -> Unit): Stopped? {
        while (true) {
            val next = try {
                file.write { take() } ?: return null
            } catch (e: UnreadableWrite) {
                logFailure("queued write", e)
                return Stopped.AppOutdated
            }
            if (next is Next.Held) return next.why
            sending()
            deliver(next as Next.Ready)?.let { return it }
        }
    }

    private sealed interface Next {
        class Ready(
            val row: Queued_write,
            val write: Write
        ) : Next

        class Held(
            val why: Stopped
        ) : Next
    }

    // Marked with its content read: from here on an edit is a write behind it.
    private fun LocalDatabase.take(): Next? {
        val row = queuedWriteQueries.next().executeAsOneOrNull() ?: return null
        val write = row.write()
        hold(write)?.let { return Next.Held(it) }
        queuedWriteQueries.setState("ATTEMPTED", row.seq)
        return Next.Ready(row, write)
    }

    // Core refuses a balance of its future, and no other date.
    private fun hold(write: Write): Stopped? {
        val at = when (write) {
            is Write.RecordBalance -> write.at
            is Write.CreateAccount -> write.initialBalance?.at
            else -> null
        }?.instant ?: return null
        val ahead = phoneAhead()
        val wait = at - (time.now() - ahead)
        return when {
            wait <= Duration.ZERO -> null

            ahead > CLOCK_TOLERANCE -> Stopped.ClockAhead(ahead)

            // Made while the clock was wrong: Core refuses it, and it is listed to be corrected.
            wait > CLOCK_TOLERANCE -> null

            else -> Stopped.Until(at + ahead)
        }
    }

    private suspend fun deliver(next: Next.Ready): Stopped? {
        val row = next.row
        val write = next.write
        val answer = try {
            calls.send { send(row.workspace_id, write) }
        } catch (e: CoreRefusal) {
            settle(row) {
                when {
                    row.isCreate && e.problem.code == "ID_TAKEN" -> landEarlier(row, write)
                    row.isRemoval && e.problem.code == "NOT_FOUND" -> land(row)
                    else -> refuse(row, write, e.problem)
                }
            }
            return null
        }
        // Read before it is marked: an answer cut short is asked for again, and is then ID_TAKEN.
        val outdated = row.isCreate && !idIn(answer.response.bodyAsText()).equals(row.entity_id, ignoreCase = true)
        settle(row) { land(row) }
        return Stopped.CoreOutdated.takeIf { outdated }
    }

    // The list's pair may not show what became of it, so the workspace is pulled whatever it says.
    private suspend fun settle(row: Queued_write, action: LocalDatabase.() -> Unit) = file.write {
        action()
        workspaceQueries.askForPull(row.workspace_id)
        rebuild(row.workspace_id)
    }

    private fun LocalDatabase.land(row: Queued_write) {
        queuedWriteQueries.setState("LANDED", row.seq)
    }

    // Refused once and resent, while an attempt before that had landed: Core has the content of then.
    private fun LocalDatabase.landEarlier(row: Queued_write, write: Write) {
        val change = write.asChange?.takeIf { !row.mayBeInCore }?.stored() ?: return land(row)
        queuedWriteQueries.setWrite(change.type, change.format.toLong(), change.payload, row.seq)
    }

    private fun LocalDatabase.refuse(
        row: Queued_write,
        write: Write,
        problem: Problem
    ) {
        val later = queuedWriteQueries.ofEntity(row.entity_id).executeAsList().filter { it.seq > row.seq && it.thing == row.thing }
        val removed = later.any { it.isRemoval }
        val newest = later.lastOrNull { it.isRevise }
        fun drop(rows: List<Queued_write>) = rows.forEach { queuedWriteQueries.deleteBySeq(it.seq) }
        when {
            // No longer wanted. An attempt before this one may have landed all the same: then it is still deleted.
            row.isCreate && removed -> {
                drop(if (row.mayBeInCore) later.filterNot { it.isRemoval } + row else later + row)
            }

            row.isRevise && (removed || newest != null) -> {
                drop(listOf(row))
            }

            else -> {
                if (row.isCreate && newest != null) {
                    val merged = write.with(newest.write()).stored()
                    queuedWriteQueries.setContent(merged.format.toLong(), merged.payload, row.seq)
                    drop(later.filter { it.isRevise })
                }
                queuedWriteQueries.setRefused(problem.stored(), row.seq)
            }
        }
    }
}

// Read before this attempt was marked.
private val Queued_write.mayBeInCore get() = state == "ATTEMPTED"

private val OccurredAt.instant
    get() = Instant.fromEpochSeconds(epochMicros.floorDiv(1_000_000L), epochMicros.mod(1_000_000L) * 1_000)

private fun idIn(body: String): String? = try {
    (QueueJson.parseToJsonElement(body) as? JsonObject).text("id")
} catch (_: SerializationException) {
    null
}

private fun Problem.stored() = buildJsonObject {
    put("code", code)
    put("title", title)
    put("detail", detail)
    put("traceId", traceId)
    putJsonArray("errors") {
        errors.forEach {
            addJsonObject {
                put("field", it.field)
                put("message", it.message)
            }
        }
    }
}.toString()
