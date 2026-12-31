package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.Decimal
import com.github.melancholic.fintrace.core.api.ListedWorkspace
import com.github.melancholic.fintrace.core.api.NoVerdict
import com.github.melancholic.fintrace.core.api.contract.WorkspaceResponse
import com.github.melancholic.fintrace.core.api.contract.WorkspaceStatus
import com.github.melancholic.fintrace.core.api.contract.client.infrastructure.HttpResponse
import com.github.melancholic.fintrace.core.api.listedWorkspaces
import com.github.melancholic.fintrace.core.data.db.Account_row
import com.github.melancholic.fintrace.core.data.db.Anchor_row
import com.github.melancholic.fintrace.core.data.db.Cached_answer
import com.github.melancholic.fintrace.core.data.db.Category_row
import com.github.melancholic.fintrace.core.data.db.Entry_row
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.data.db.Owner
import com.github.melancholic.fintrace.core.data.db.Workspace
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Instant

internal const val FEED_PAGE_SIZE = 1_000

// Ends the whole pass, whatever was being asked.
private class Halt(
    val why: Stopped,
) : Exception("The pass stopped")

internal fun halting(e: Exception): Stopped? = when (e) {
    is Halt -> {
        e.why
    }

    is Erased -> {
        Stopped.SignInNeeded
    }

    is NoVerdict -> {
        when {
            e.isUnknownRoute -> Stopped.CoreOutdated
            e.status == 401 -> Stopped.SignInNeeded
            e.status == 403 -> Stopped.NoAccess(e.status)
            else -> Stopped.Unavailable(e.status)
        }
    }

    // Timeouts too.
    is IOException -> {
        Stopped.Offline
    }

    else -> {
        null
    }
}

// Core's answer arrived, and this version cannot make sense of it.
private class Unreadable(
    cause: Exception,
) : Exception("Cannot read ${cause::class.simpleName}")

private inline fun <T> reading(read: () -> T): T = try {
    read()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    if (halting(e) != null) throw e
    throw Unreadable(e)
}

private class Copy(
    val accounts: List<Account_row>,
    val categories: List<Category_row>,
    val anchors: List<Anchor_row>,
    val entries: Collection<Entry_row>,
    val totals: Answer,
    val balances: Map<String, Long>,
)

private class Answer(
    val parameters: String,
    val body: String,
)

private val Exception.isServerError get() = this is NoVerdict && status in 500..599

private fun userOf(state: SessionState) = (state as? SessionState.SignedIn)?.user?.id

// One pass of the sync: the replay, then the pull (contracts 3.7).
internal class CorePull(
    private val store: LocalStore,
    private val session: Session,
    private val tokens: AccessTokens,
    private val connection: Connection,
    private val clock: PhoneClock,
    private val engine: HttpClientEngine,
    private val zone: () -> String,
    private val time: Clock = Clock.System,
) {
    private val balanceCheck = BalanceCheck()

    // By the last answer of Core.
    private var phoneAhead = Duration.ZERO

    // Named in the log when something unexpected happens.
    private var stage = ""

    // Why the pass did not finish; null when it did.
    suspend fun pass(activity: (SyncState.Activity) -> Unit = {}, report: (SyncState.Progress) -> Unit = {}): Stopped? = try {
        stage = "start"
        signedInPass(activity, report)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        halting(e) ?: unexpected(e)
    }

    private fun unexpected(e: Exception): Stopped = when (e) {
        is CoreRefusal -> {
            Stopped.Unavailable(e.status)
        }

        is Unreadable -> {
            Stopped.AppOutdated
        }

        else -> {
            logFailure(stage, e)
            Stopped.Failed
        }
    }

    private suspend fun signedInPass(activity: (SyncState.Activity) -> Unit, report: (SyncState.Progress) -> Unit): Stopped? {
        session.state.first { it != SessionState.Starting }
        val file = store.current() ?: return Stopped.SignInNeeded
        val settings = connection.settings.value
        val access = listOfNotNull(
            settings.accessClientId?.let { "CF-Access-Client-Id" to it },
            settings.accessClientSecret?.let { "CF-Access-Client-Secret" to it },
        ).toMap()
        var sent: String? = null
        val onDate = { core: Instant -> phoneAhead = time.now() - core }
        return CoreClient(settings.baseUrl, engine, access, onDate, token = { token(file).also { sent = it } }).use { client ->
            Pass(file, client) { sent?.let { tokens.refused(it) } }.run(activity, report)
        }
    }

    private suspend fun token(file: LocalFile): String {
        val token =
            try {
                tokens.current()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                throw Halt(Stopped.Offline)
            }
        requireSameUser(file)
        return token ?: throw Halt(Stopped.SignInNeeded)
    }

    // A sign-in of another user in the middle of a pass must not fill this user's file.
    private fun requireSameUser(file: LocalFile) {
        val user = userOf(session.state.value) ?: throw Halt(Stopped.SignInNeeded)
        if (user != file.userId) throw Halt(Stopped.AnotherUser)
    }

    private inner class Pass(
        private val file: LocalFile,
        private val client: CoreClient,
        private val renew: suspend () -> Unit,
    ) : CoreCalls {
        private val day = clock.today.value
        private val today = day.toString()

        override suspend fun <T> send(request: suspend CoreClient.() -> T): T {
            stage = "request"
            return try {
                client.request()
            } catch (e: NoVerdict) {
                if (e.status != 401) throw e
                try {
                    renew()
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Exception) {
                    throw Halt(Stopped.Offline)
                }
                client.request()
            }
        }

        // Sent and read apart: what fails before an answer is the phone's own failure.
        private suspend fun <R : Any, T> ask(request: suspend CoreClient.() -> HttpResponse<R>, read: (R) -> T,): T {
            val response = send(request)
            return reading { read(response.body()) }
        }

        suspend fun run(activity: (SyncState.Activity) -> Unit, report: (SyncState.Progress) -> Unit): Stopped? {
            val user = ask({ users.getCurrentProfile() }) { it.id }
            if (user != file.userId || !own()) return Stopped.AnotherUser

            val held = replay { activity(SyncState.Activity.SENDING) }
            activity(SyncState.Activity.PULLING)
            // Why the queue is not empty matters more than what a pull met.
            return pull(report).let { held ?: it }
        }

        // A write Core cannot take now must not keep the phone from its news.
        private suspend fun replay(sending: () -> Unit): Stopped? = try {
            Replay(file, this, time) { phoneAhead }.run(sending)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val stop = halting(e)
            if (stop != null && stop != Stopped.CoreOutdated && !e.isServerError) throw e
            stop ?: unexpected(e)
        }

        private suspend fun pull(report: (SyncState.Progress) -> Unit): Stopped? {
            val answer = send { workspaces.getWorkspaces(includeArchived = true) }
            val listed = reading { listedWorkspaces(answer.response.bodyAsText()) }.filterNot {
                it is ListedWorkspace.Readable && it.workspace.status == WorkspaceStatus.DELETED
            }
            stage = "save"
            file.write { keepList(listed) }

            var failed: Stopped? = Stopped.AppOutdated.takeIf { listed.any { it is ListedWorkspace.Unreadable } }
            val waiting = needingWork(listed)
            val of = waiting.size
            while (waiting.isNotEmpty()) {
                // Asked each time: one opened during the pass comes next.
                val open = file.read { ownerQueries.read().executeAsOneOrNull()?.open_workspace_id }
                val next = waiting.firstOrNull { it.first.id == open } ?: waiting.first()
                waiting.remove(next)
                val (workspace, row) = next
                report(SyncState.Progress(of - waiting.size - 1, of, WorkspaceId(workspace.id)))
                try {
                    bring(workspace, row)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val stop = halting(e)
                    // A 5xx may be this workspace's own; anything else halting would meet the next one too.
                    if (stop != null && !e.isServerError) return stop
                    val why = stop ?: unexpected(e)
                    if (failed == null || why !is Stopped.Unavailable) failed = why
                }
            }
            return failed
        }

        // What this pass asks Core for, by recent use.
        private suspend fun needingWork(listed: List<ListedWorkspace>): MutableList<Pair<WorkspaceResponse, Workspace>> {
            val answered = listed.filterIsInstance<ListedWorkspace.Readable>()
                .map { it.workspace }
                .filterNot { it.status == WorkspaceStatus.IMPORTING }
                .associateBy { it.id }
            return file.read { workspaceQueries.listed().executeAsList() }
                .sortedWith(byRecentUse)
                .mapNotNull { row -> answered[row.id]?.let { it to row } }
                .filter { (_, row) -> row.changed() || row.balances_day != today }
                .toMutableList()
        }

        // The pair is the list's, read before the pull: a write landing during it brings another.
        private fun Workspace.changed() = pulled_version == null || pulled_version != version || pulled_touched_at != touched_at

        private suspend fun own(): Boolean = file.write {
            val owner = ownerQueries.read().executeAsOneOrNull()
            if (owner == null) ownerQueries.insertRow(Owner(1, file.userId, null))
            owner == null || owner.user_id == file.userId
        }

        private suspend fun bring(workspace: WorkspaceResponse, row: Workspace) {
            if (row.changed()) {
                keep(row, fetch(workspace))
            } else {
                refresh(row, workspace)
            }
        }

        private suspend fun fetch(workspace: WorkspaceResponse): Copy {
            val id = workspace.id
            val accounts = ask({ accounts.getAccount1(id, includeArchived = true) }) { it.items }
            val answered = balances(id)
            val balances = reading { answered.mapValues { it.value.toTenThousandths() } }
            val categories = ask({ categories.getAllCategories(id, includeArchived = true) }) { answer ->
                answer.items.map { it.row() }
            }
            val anchors = accounts.flatMap { account ->
                ask({ anchors.getAllBalanceAnchors(id, account.id) }) { answer -> answer.items.map { it.row() } }
            }
            return Copy(
                accounts = reading { accounts.map { it.row(answered[it.id]) } },
                balances = balances,
                categories = categories,
                anchors = anchors,
                entries = entries(id),
                totals = totals(workspace),
            )
        }

        private suspend fun entries(workspace: String): Collection<Entry_row> {
            // An entry re-dated between two pages can come twice: the later answer stands. One it skips this way
            // comes with the next pull, its write having moved the workspace's pair.
            val entries = LinkedHashMap<Pair<String, String>, Entry_row>()
            var older: String? = null
            do {
                val (rows, next) = ask({
                    workspaces.getWorkspaceFeed(workspace, size = FEED_PAGE_SIZE, older = older)
                }) { page -> page.items.flatMap { it.rows(workspace) } to page.page.older }
                rows.forEach { entries[it.id to it.side] = it }
                older = next
            } while (older != null)
            return entries.values
        }

        private suspend fun balances(workspace: String): Map<String, Decimal> =
            ask({ statistics.getBalancesByAccounts(workspace, zone(), day) }) { answer ->
                answer.balances.associate { it.accountId to it.balance }
            }

        private suspend fun totals(workspace: WorkspaceResponse): Answer {
            val response = send {
                statistics.getBalancesByCurrencies(
                    workspace.id,
                    zone(),
                    asOf = day,
                    targetCurrency = workspace.defaultCurrency,
                )
            }
            val body = reading {
                // Unreadable now rather than once kept.
                response.response.bodyAsText().also { readTotals(it) }
            }
            return Answer("asOf=$today&targetCurrency=${workspace.defaultCurrency}", body)
        }

        private suspend fun keep(row: Workspace, copy: Copy) = commit {
            accountRowQueries.deleteLayer(row.id, 0)
            categoryRowQueries.deleteLayer(row.id, 0)
            anchorRowQueries.deleteLayer(row.id, 0)
            entryRowQueries.deleteLayer(row.id, 0)
            copy.accounts.forEach { accountRowQueries.insertRow(it) }
            copy.categories.forEach { categoryRowQueries.insertRow(it) }
            copy.anchors.forEach { anchorRowQueries.insertRow(it) }
            copy.entries.forEach { entryRowQueries.insertRow(it) }
            keepTotals(row.id, copy.totals.parameters, copy.totals.body, now())
            val again = balanceCheck.asksForPull(this, row, today, copy.balances)
            workspaceQueries.setPulled(row.version.takeUnless { again }, row.touched_at, today, now(), row.id)
            queuedWriteQueries.deleteLanded(row.id)
            rebuild(row.id)
        }

        private suspend fun refresh(row: Workspace, workspace: WorkspaceResponse) {
            val answered = balances(workspace.id)
            val balances = reading { answered.mapValues { it.value.toTenThousandths() } }
            val totals = totals(workspace)
            commit {
                balances.forEach { (account, balance) ->
                    accountRowQueries.setBalance(balance, account)
                }
                keepTotals(workspace.id, totals.parameters, totals.body, now())
                workspaceQueries.setBalancesDay(today, workspace.id)
                if (balanceCheck.asksForPull(this, row, today, balances)) {
                    workspaceQueries.setPulled(null, row.pulled_touched_at, today, row.pulled_at, row.id)
                }
                rebuild(workspace.id)
            }
        }

        private suspend fun commit(block: LocalDatabase.() -> Unit) {
            requireSameUser(file)
            stage = "save"
            file.write(block)
        }
    }

    private fun now() = time.now().let { it.epochSeconds * 1_000_000 + it.nanosecondsOfSecond / 1_000 }

    private fun LocalDatabase.keepList(listed: List<ListedWorkspace>) {
        val known = workspaceQueries.listed().executeAsList().map { it.id }.toSet()
        listed.forEachIndexed { position, item ->
            when (item) {
                is ListedWorkspace.Readable -> {
                    with(item.workspace) {
                        val touched = touchedAt?.toString()
                        if (id in known) {
                            workspaceQueries.updateListed(
                                position.toLong(),
                                name,
                                status.name,
                                defaultCurrency,
                                version,
                                touched,
                                id,
                            )
                        } else {
                            workspaceQueries.insertRow(
                                Workspace(
                                    id, position.toLong(), name, status.name, defaultCurrency, version, touched,
                                    null, null, null, null, 0,
                                ),
                            )
                        }
                    }
                }

                is ListedWorkspace.Unreadable -> {
                    workspaceQueries.setPresent(item.id)
                }
            }
        }
        (known - listed.map { it.id }.toSet()).forEach { leave(it) }
        // Unless all of it was unreadable: then "none" must not be said.
        if (listed.isEmpty() || listed.any { it is ListedWorkspace.Readable }) {
            cachedAnswerQueries.insertRow(Cached_answer(NO_WORKSPACE, LIST_FETCHED, "", now()))
        }
    }

    // Off Core's list: kept only while it has writes to settle.
    private fun LocalDatabase.leave(workspace: String) {
        if (queuedWriteQueries.unsettledOfWorkspace(workspace).executeAsOne() > 0) {
            workspaceQueries.setGone(workspace)
            return
        }
        for (layer in 0L..1L) {
            accountRowQueries.deleteLayer(workspace, layer)
            categoryRowQueries.deleteLayer(workspace, layer)
            anchorRowQueries.deleteLayer(workspace, layer)
            entryRowQueries.deleteLayer(workspace, layer)
        }
        queuedWriteQueries.deleteOfWorkspace(workspace)
        balanceEffectQueries.deleteOfWorkspace(workspace)
        cachedAnswerQueries.deleteOfWorkspace(workspace)
        workspaceQueries.deleteById(workspace)
    }
}
