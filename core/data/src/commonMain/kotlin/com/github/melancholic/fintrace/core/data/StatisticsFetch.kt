package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.contract.CategoryKind
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.YearMonth
import kotlinx.io.IOException
import kotlin.time.Instant

private fun LocalDatabase.openWorkspace() = ownerQueries.read().executeAsOneOrNull()?.open_workspace_id

// The statistics page asks six. OkHttp opens five to one host by default, and the sync needs one of them.
private const val AT_ONCE = 4

internal fun interface StatisticsRefresh {
    suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped?
}

// The lowest matters most: what the user can act on, before what only time mends.
private val Stopped.rank
    get() = when (this) {
        Stopped.AnotherUser -> 0
        Stopped.SignInNeeded -> 1
        is Stopped.NoAccess -> 2
        Stopped.Offline -> 3
        Stopped.AppOutdated -> 4
        Stopped.Failed -> 5
        else -> 6
    }

private fun stopped(e: Exception): Stopped = halting(e) ?: when (e) {
    is SignInNeeded -> {
        Stopped.SignInNeeded
    }

    is CoreRefusal -> {
        Stopped.Unavailable(e.status)
    }

    else -> {
        logFailure("statistics", e)
        Stopped.Failed
    }
}

internal class StatisticsFetch(
    private val store: LocalStore,
    private val session: Session,
    tokens: AccessTokens,
    private val connection: Connection,
    private val engine: HttpClientEngine,
    private val zone: () -> String,
    private val cache: StatisticsCache,
    private val permits: Semaphore = Semaphore(AT_ONCE),
) {
    // As the pull: a token that cannot be renewed is for want of a network.
    private val tokens = object : AccessTokens by tokens {
        override suspend fun current(): String? = try {
            tokens.current()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw IOException("No token")
        }
    }

    suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped? = try {
        session.state.first { it != SessionState.Starting }
        val file = store.current()
        if (file == null) {
            Stopped.SignInNeeded
        } else {
            // What the charts still waiting would meet as well.
            val halted = MutableStateFlow<Stopped?>(null)
            coroutineScope { charts.map { async { fetch(file, workspace.value, filter, it, halted) } }.awaitAll() }
                .filterNotNull()
                .minByOrNull { it.rank }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        stopped(e)
    }

    // This month of the open workspace as the main page first shows it, and its days for the feed's headings, given up
    // once that workspace is left.
    suspend fun prefetch(): Unit = coroutineScope {
        val open = store.current()?.read { openWorkspace() } ?: return@coroutineScope
        val today = cache.day(cache.now())
        val month = Period.Month(YearMonth(today.year, today.month))
        val charts = setOf(
            Chart.CashFlow(month),
            Chart.SixMonths(month),
            Chart.Balance(month),
            Chart.Categories(month, Kind.EXPENSE),
            Chart.Accounts(month),
            Chart.Weekdays(month),
            Chart.Days(month),
        )
        val fetching = launch { refresh(WorkspaceId(open), StatisticsFilter(), charts) }
        // Nothing open either once the user has signed out.
        val leaving = launch {
            store.watch<String?>(null) { openWorkspace() }.first { it != open }
            fetching.cancel()
        }
        fetching.join()
        leaving.cancel()
    }

    private suspend fun fetch(
        file: LocalFile,
        workspace: String,
        filter: StatisticsFilter,
        chart: Chart,
        halted: MutableStateFlow<Stopped?>,
    ): Stopped? = guarded(file) {
        // A fresh answer waits for no permit.
        if (due(file, workspace, filter, chart, cache.now()) == null) return@guarded null
        permits.withPermit {
            halted.value ?: guarded(file) { send(file, workspace, filter, chart) }.also {
                if (it == Stopped.Offline || it == Stopped.SignInNeeded) halted.value = it
            }
        }
    }

    // One chart's failure is its own, and must not cancel the others.
    private suspend fun guarded(file: LocalFile, block: suspend () -> Stopped?): Stopped? = try {
        block()
    } catch (e: CancellationException) {
        currentCoroutineContext().ensureActive()
        // UserClient cancels a request another user's token would carry.
        left(file)
    } catch (e: Exception) {
        stopped(e)
    }

    // What to ask Core for at this moment; null when nothing, or when the answer held is fresh.
    private suspend fun due(
        file: LocalFile,
        workspace: String,
        filter: StatisticsFilter,
        chart: Chart,
        at: Instant,
    ): Asking? = file
        .read {
            // Before the first pull the accounts, and so the currency, are not known. A workspace gone has nothing to ask.
            val row = workspaceQueries.byId(workspace).executeAsOneOrNull()?.takeIf { it.gone == 0L }
            if (row?.pulled_at == null) null else asking(workspace, chart, filter, cache.day(at))
        }?.takeUnless { cache.isFresh(file, workspace, it.request) }

    private suspend fun send(
        file: LocalFile,
        workspace: String,
        filter: StatisticsFilter,
        chart: Chart
    ): Stopped? {
        // Built now and dated by the same moment: the permit, or the token, may be had only after midnight.
        val sentAt = cache.now()
        val asking = due(file, workspace, filter, chart, sentAt) ?: return null
        return UserClient(file.userId, session, tokens, connection, engine).use { client ->
            val body = client.call { ask(workspace, asking).bodyAsText() }
            keep(file, workspace, asking, chart.reader(), body, sentAt)
        }
    }

    // Why this file's user is not the one signed in; null while they are.
    private fun left(file: LocalFile): Stopped? = when (signedInUser(session.state.value)) {
        file.userId -> null
        null -> Stopped.SignInNeeded
        else -> Stopped.AnotherUser
    }

    private suspend fun keep(
        file: LocalFile,
        workspace: String,
        asking: Asking,
        read: (String, Asking) -> Any,
        body: String,
        sentAt: Instant,
    ): Stopped? {
        // A body this version cannot read must not replace one it can.
        try {
            val _ = read(body, asking)
        } catch (e: Exception) {
            logFailure("statistics", e)
            return Stopped.AppOutdated
        }
        var dropped = false
        val kept = cache.keep(file, workspace, asking.request, body, sentAt) {
            val there = workspaceQueries.byId(workspace).executeAsOneOrNull()?.gone == 0L
            (there && left(file) == null).also { dropped = !it }
        }
        return when {
            kept -> null

            // Nobody is owed an answer for a workspace that is no more.
            dropped -> left(file)

            // Too large to be read back.
            else -> Stopped.Failed
        }
    }

    private suspend fun CoreClient.ask(workspace: String, asking: Asking) = with(asking.request) {
        val zone = zone()
        val from = asking.from
        val to = asking.to
        val ids = accounts.map { it.value }.sorted().toSet().ifEmpty { null }
        when (endpoint) {
            Endpoint.CASH_FLOW -> statistics.getCashflow(
                workspace,
                zone,
                checkNotNull(granularity),
                from,
                to,
                accountIds = ids,
                includeTransfers = includeTransfers,
                targetCurrency = currency,
            ).response

            Endpoint.SERIES -> statistics.getBalancesSeries(
                workspace,
                zone,
                checkNotNull(granularity),
                from,
                to,
                accountIds = ids,
                targetCurrency = currency,
            ).response

            Endpoint.CATEGORIES -> statistics.getCategoryTotals(
                workspace,
                zone,
                if (kind == Kind.INCOME) CategoryKind.INCOME else CategoryKind.EXPENSE,
                from = from,
                to = to,
                accountIds = ids,
                targetCurrency = currency,
            ).response

            Endpoint.ACCOUNTS -> statistics.getBalancesByAccounts(workspace, zone, asOf = to, since = from).response

            Endpoint.WEEKDAYS -> statistics.getWeekdays(
                workspace,
                zone,
                from,
                to,
                accountIds = ids,
                targetCurrency = currency,
            ).response
        }
    }
}
