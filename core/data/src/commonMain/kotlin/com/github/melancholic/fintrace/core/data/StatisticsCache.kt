package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.contract.Granularity
import com.github.melancholic.fintrace.core.data.db.Cached_answer
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.YearMonth
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.yearMonth
import kotlin.time.Clock
import kotlin.time.Instant

private const val PREFIX = "statistics/"
private const val TOTAL_BYTES = 8L * 1024 * 1024

// Android reads a row through a cursor window: see AndroidDatabaseFiles.
private const val BODY_BYTES = 2 * 1024 * 1024

internal enum class Endpoint(
    val path: String
) {
    CASH_FLOW("cashflow"),
    SERIES("balances/series"),
    CATEGORIES("categories/totals"),
    ACCOUNTS("balances/accounts"),
    WEEKDAYS("weekdays"),
}

// The days a request is kept under. Not those sent: they stop at today, and the answer would be lost at midnight.
internal sealed interface Span {
    data class Days(
        val first: LocalDate,
        val last: LocalDate
    ) : Span

    // The six months ending with this one.
    data class Months(
        val last: YearMonth
    ) : Span

    data object AllTime : Span

    companion object {
        fun of(period: Period): Span = when (period) {
            is Period.Dated -> Days(period.first, period.last)
            Period.AllTime -> AllTime
        }

        // Null for a period not begun.
        fun sixMonths(period: Period, today: LocalDate): Span? = period.sixMonths(today)?.let { Months(it.to.yearMonth) }
    }
}

// What tells one answer from another. A parameter an endpoint does not take stays null, or empty.
internal data class StatisticsRequest(
    val endpoint: Endpoint,
    val span: Span,
    val currency: String,
    val accounts: Set<AccountId> = emptySet(),
    val granularity: Granularity? = null,
    val kind: Kind? = null,
    val includeTransfers: Boolean? = null,
) {
    val key: String
        get() {
            val parameters = listOfNotNull(
                when (span) {
                    is Span.Days -> "from=${span.first}&to=${span.last}"
                    is Span.Months -> "months=${span.last}"
                    Span.AllTime -> "allTime"
                },
                granularity?.let { "granularity=${it.name}" },
                kind?.let { "kind=${it.name}" },
                includeTransfers?.let { "includeTransfers=$it" },
                "targetCurrency=$currency",
                accounts.takeIf { it.isNotEmpty() }?.let { ids -> "accountIds=" + ids.map { it.value }.sorted().joinToString(",") },
            )
            return "$PREFIX${endpoint.path}?${parameters.joinToString("&")}"
        }

    companion object {
        // Null for a key another version wrote its own way.
        fun parse(key: String): StatisticsRequest? = runCatching {
            val path = key.removePrefix(PREFIX).substringBefore('?')
            val parameters = key.substringAfter('?').split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val span = when {
                "allTime" in parameters -> Span.AllTime
                "months" in parameters -> Span.Months(YearMonth.parse(parameters.getValue("months")))
                else -> Span.Days(LocalDate.parse(parameters.getValue("from")), LocalDate.parse(parameters.getValue("to")))
            }
            StatisticsRequest(
                endpoint = Endpoint.entries.first { it.path == path },
                span = span,
                currency = parameters.getValue("targetCurrency"),
                accounts = parameters["accountIds"]?.split(',')?.map(::AccountId)?.toSet().orEmpty(),
                granularity = parameters["granularity"]?.let { name -> Granularity.entries.first { it.name == name } },
                kind = parameters["kind"]?.let(Kind::valueOf),
                includeTransfers = parameters["includeTransfers"]?.toBooleanStrict(),
            ).takeIf { it.key == key }
        }.getOrNull()
    }
}

internal data class HeldStatistics(
    val request: StatisticsRequest,
    val at: Instant
)

// Null for a workspace the phone does not have.
internal fun LocalDatabase.currencyOf(workspace: String, filter: StatisticsFilter): String? =
    filter.currency ?: workspaceQueries.byId(workspace).executeAsOneOrNull()?.default_currency

internal fun LocalDatabase.heldStatistics(workspace: String): List<HeldStatistics> =
    cachedAnswerQueries.statisticsOfWorkspace(workspace).executeAsList().mapNotNull { row ->
        StatisticsRequest.parse(row.request)?.let { HeldStatistics(it, instant(row.fetched_at)) }
    }

private fun micros(at: Instant) = at.epochSeconds * 1_000_000 + at.nanosecondsOfSecond / 1_000

private fun LocalDatabase.prune(workspace: String, written: String) {
    val rows = cachedAnswerQueries.statisticsSizes().executeAsList()
    var total = rows.sumOf { it.bytes }
    for (row in rows) {
        if (total <= TOTAL_BYTES) break
        if (row.workspace_id == workspace && row.request == written) continue
        cachedAnswerQueries.deleteRequest(row.workspace_id, row.request)
        total -= row.bytes
    }
}

// Core's statistics answers in cached_answer, under `statistics/`.
internal class StatisticsCache(
    private val store: LocalStore,
    private val time: Clock = Clock.System,
    private val zone: () -> TimeZone = { TimeZoneContext.System.currentTimeZone() },
    private val parsing: CoroutineDispatcher = Dispatchers.Default,
) {
    // False for a body too large to read back: the one held stays. `fetchedAt` is when Core was asked.
    suspend fun keep(
        file: LocalFile,
        workspace: String,
        request: StatisticsRequest,
        body: String,
        fetchedAt: Instant,
    ): Boolean {
        if (body.encodeToByteArray().size > BODY_BYTES) return false
        file.write {
            cachedAnswerQueries.insertRow(Cached_answer(workspace, request.key, body, micros(fetchedAt)))
            prune(workspace, request.key)
        }
        return true
    }

    // `request` is built on the database thread, where the workspace's currency is; `parse` runs off it.
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <T> watch(
        workspace: String,
        request: LocalDatabase.() -> StatisticsRequest?,
        parse: (String) -> T,
    ): Flow<Fetched<T>?> = store
        // The time alone: every change of any table asks again, and a body is large.
        .watch<Pair<String, Long>?>(null) {
            request()?.key?.let { key ->
                cachedAnswerQueries.fetchedAt(workspace, key).executeAsOneOrNull()?.let { key to it }
            }
        }.mapLatest { held -> held?.let { answer(workspace, it.first, parse) } }

    private suspend fun <T> answer(
        workspace: String,
        key: String,
        parse: (String) -> T
    ): Fetched<T>? = try {
        store.current()?.read { cachedAnswerQueries.answer(workspace, key).executeAsOneOrNull() }?.let {
            Fetched(withContext(parsing) { parse(it.body) }, instant(it.fetched_at))
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A newer version's answer after a downgrade, or the file closed by a sign-out.
        logFailure("read", e)
        null
    }

    // Fetched since the last pull that found a change, on the phone's today, and not by a clock since set back.
    suspend fun isFresh(
        file: LocalFile,
        workspace: String,
        request: StatisticsRequest
    ): Boolean = file.read {
        val fetched = cachedAnswerQueries.fetchedAt(workspace, request.key).executeAsOneOrNull() ?: return@read false
        val pulled = workspaceQueries.byId(workspace).executeAsOneOrNull()?.pulled_at
        val now = time.now()
        val zone = zone()
        (pulled == null || fetched >= pulled) &&
            fetched <= micros(now) &&
            instant(fetched).toLocalDateTime(zone).date == now.toLocalDateTime(zone).date
    }
}
