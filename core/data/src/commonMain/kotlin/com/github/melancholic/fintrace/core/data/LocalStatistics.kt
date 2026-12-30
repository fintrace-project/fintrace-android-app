package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreJson
import com.github.melancholic.fintrace.core.api.contract.BalancesByCurrenciesResponse
import com.github.melancholic.fintrace.core.data.db.Cached_answer
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

private const val TOTALS = "balances/currencies?"

internal fun LocalDatabase.keepTotals(
    workspace: String,
    parameters: String,
    body: String,
    fetchedAt: Long
) {
    cachedAnswerQueries.deleteLike(workspace, "$TOTALS%")
    cachedAnswerQueries.insertRow(Cached_answer(workspace, TOTALS + parameters, body, fetchedAt))
}

// Throws for a body this version cannot read.
internal fun readTotals(body: String): Totals {
    val totals = CoreJson.decodeFromString<BalancesByCurrenciesResponse>(body).totals
    val byCurrency = totals.byCurrency.map { Money(Amount(it.total.toTenThousandths()), it.currency) }
    // One that covers nothing would read as a total of zero.
    val converted = totals.converted?.takeIf { it.coveredCurrencies.isNotEmpty() }
    val left = converted?.let { sum ->
        byCurrency.filter { it.amount != Amount(0) && it.currency !in sum.coveredCurrencies }.map { it.currency }
    }
    return Totals(
        byCurrency = byCurrency,
        converted = converted?.let { Money(Amount(it.total.toTenThousandths()), it.currency) },
        ratesAsOf = converted?.ratesAsOf,
        withoutRate = left.orEmpty(),
    )
}

internal class LocalStatistics(
    private val store: LocalStore,
    private val cache: StatisticsCache,
    private val today: StateFlow<LocalDate>,
    private val refresher: StatisticsRefresh,
) : Statistics {
    override fun totals(workspace: WorkspaceId): Flow<Fetched<Totals>?> = store.watch<Fetched<Totals>?>(null) {
        cachedAnswerQueries.latest(workspace.value, "$TOTALS%").executeAsOneOrNull()?.let {
            // An answer kept by a newer version may not be readable after a downgrade.
            val totals = runCatching { readTotals(it.body) }.getOrNull() ?: return@let null
            Fetched(totals, Instant.fromEpochSeconds(it.fetched_at / 1_000_000))
        }
    }

    // Asked again when the day changes: a period may have begun, and the six months may have moved.
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <T> answers(
        workspace: WorkspaceId,
        chart: Chart,
        filter: StatisticsFilter,
        read: (String, Asking) -> T,
    ): Flow<Fetched<T>?> = today.flatMapLatest { day ->
        cache.watch(workspace.value, { asking(workspace.value, chart, filter, day) }, read)
    }

    override fun cashFlow(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.CashFlow(period), filter, ::readCashFlow)

    override fun sixMonths(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.SixMonths(period), filter, ::readCashFlow)

    override fun balance(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.Balance(period), filter, ::readBalance)

    override fun categories(
        workspace: WorkspaceId,
        period: Period,
        kind: Kind,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.Categories(period, kind), filter, ::readCategories)

    override fun accounts(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.Accounts(period), filter, ::readAccounts)

    override fun weekdays(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.Weekdays(period), filter, ::readWeekdays)

    override fun days(
        workspace: WorkspaceId,
        period: Period.Dated,
        filter: StatisticsFilter
    ) = answers(workspace, Chart.Days(period), filter, ::readDays)

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter): Flow<Period.Dated?> = today.flatMapLatest { day ->
        store.watch<Period.Dated?>(null) { lastHeld(workspace.value, filter, day) }
    }

    override suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ) = refresher.refresh(workspace, filter, charts)
}
