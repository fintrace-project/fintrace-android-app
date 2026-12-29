package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

// Core's last answers kept on the phone. Every Flow answers null for one never fetched, or for a period not begun.
// An answer of an earlier day is still the period's: it goes as far as the day it was fetched.
interface Statistics {
    fun totals(workspace: WorkspaceId): Flow<Fetched<Totals>?>

    fun cashFlow(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<CashFlow>?>

    fun sixMonths(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<CashFlow>?>

    fun balance(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<BalanceHistory>?>

    fun categories(
        workspace: WorkspaceId,
        period: Period,
        kind: Kind,
        filter: StatisticsFilter,
    ): Flow<Fetched<CategoryTotals>?>

    fun accounts(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<AccountBalances>?>

    fun weekdays(
        workspace: WorkspaceId,
        period: Period,
        filter: StatisticsFilter
    ): Flow<Fetched<WeekdayAverages>?>

    fun days(
        workspace: WorkspaceId,
        period: Period.Dated,
        filter: StatisticsFilter
    ): Flow<Fetched<DailySpending>?>

    // The latest month or year whose cash flow is on the phone under this filter, a month before its year.
    fun lastHeld(workspace: WorkspaceId, filter: StatisticsFilter): Flow<Period.Dated?>

    // Asks Core for those out of date and returns when the Flows have them. Null when none is left out of date,
    // else why: what did arrive is kept.
    suspend fun refresh(
        workspace: WorkspaceId,
        filter: StatisticsFilter,
        charts: Set<Chart>
    ): Stopped?
}

data class StatisticsFilter(
    val accounts: Set<AccountId> = emptySet(), // none picked: every account, the archived ones too
    val currency: String? = null, // null: the workspace's own
) {
    // Across several accounts a transfer only moves money between them.
    val countsTransfers: Boolean get() = accounts.size == 1
}

sealed interface Chart {
    val period: Period

    data class CashFlow(
        override val period: Period
    ) : Chart

    data class SixMonths(
        override val period: Period
    ) : Chart

    data class Balance(
        override val period: Period
    ) : Chart

    data class Categories(
        override val period: Period,
        val kind: Kind
    ) : Chart

    data class Accounts(
        override val period: Period
    ) : Chart

    data class Weekdays(
        override val period: Period
    ) : Chart

    // Of all time a year is asked for at once: Core answers 2,000 days at most.
    data class Days(
        override val period: Period.Dated
    ) : Chart
}

data class Fetched<out T>(
    val value: T,
    val at: Instant
)

data class Totals(
    val byCurrency: List<Money>,
    val converted: Money?, // null when Core had no rate
    val ratesAsOf: LocalDate?,
    val withoutRate: List<String>, // held, and not in `converted`; none where there is no converted total
)
