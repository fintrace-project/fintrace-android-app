package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Cached_answer
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

// A workspace this phone imports into takes no entries. The mark is a row of cached_answer, so it outlives the process.
private const val MARK = "import-block"

// An import still not in Core this long after its file was sent is not coming.
private val LONGEST = 7.minutes

// Either way round: a clock set back must not hold it for ever.
internal fun lasts(since: Long, now: Instant) = (now.toEpochMilliseconds() - since).milliseconds.absoluteValue < LONGEST

internal fun LocalDatabase.markedSince(workspace: String, now: Instant): Long? =
    cachedAnswerQueries.latest(workspace, MARK).executeAsOneOrNull()?.fetched_at?.takeIf { lasts(it, now) }

internal fun LocalDatabase.mark(workspace: String, since: Long?) {
    if (since == null) {
        cachedAnswerQueries.deleteLike(workspace, MARK)
    } else {
        cachedAnswerQueries.insertRow(Cached_answer(workspace, MARK, "", since))
    }
}

// Those the ledger shows as importing: marked, and not yet known to be anything but empty.
internal fun LocalDatabase.blocked(now: Instant): Set<String> {
    val marked = cachedAnswerQueries.ofRequest(MARK).executeAsList()
        .filter { lasts(it.fetched_at, now) }
        .map { it.workspace_id }
        .toSet()
    if (marked.isEmpty()) return marked
    val new = workspaceQueries.listed().executeAsList().filter { it.status == WorkspaceStatus.NEW.name }.map { it.id }
    return marked intersect new.toSet()
}

// Takes a mark away when its time is over: nothing else would tell the screens.
internal class ImportBlocks(
    private val store: LocalStore,
    private val time: Clock,
    scope: CoroutineScope,
    private val pause: Duration = 30.seconds,
) {
    init {
        scope.launch {
            store.watch(emptyList()) { cachedAnswerQueries.ofRequest(MARK).executeAsList() }.collectLatest { marks ->
                while (marks.isNotEmpty()) {
                    val over = marks.filterNot { lasts(it.fetched_at, time.now()) }
                    if (over.isNotEmpty()) {
                        try {
                            store.current()?.write {
                                over.filter { markedSince(it.workspace_id, time.now()) == null }
                                    .forEach { mark(it.workspace_id, null) }
                            }
                            break
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            logFailure("an import's end", e)
                        }
                    }
                    delay(pause)
                }
            }
        }
    }
}
