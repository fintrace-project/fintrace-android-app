package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.contract.Granularity
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth

// One request: what it is kept under, what is sent beyond that, and how its answer is read. Fetching and reading
// both get it from `asking`, so they cannot disagree on a key.
internal data class Asking(
    val request: StatisticsRequest,
    val from: LocalDate?, // null: Core starts at the first entry
    val to: LocalDate, // of balances by account, the day they are asked as of
    val own: Boolean, // the accounts share a currency: its own figures are read, not the converted ones
    val picked: Set<AccountId>, // empty: every account
)

// Null for a period not begun, a workspace the phone does not have, or accounts picked that are not Core's yet.
internal fun LocalDatabase.asking(
    workspace: String,
    chart: Chart,
    filter: StatisticsFilter,
    today: LocalDate,
): Asking? {
    val period = chart.period
    val bounds = (if (chart is Chart.SixMonths) period.sixMonths(today) else period.bounds(today)) ?: return null
    val default = workspaceQueries.byId(workspace).executeAsOneOrNull()?.default_currency ?: return null
    // Core's accounts alone: it refuses an id it does not know.
    val accounts = accountRowQueries.pulledCurrencies(workspace).executeAsList()
    val picked = accounts.map { AccountId(it.id) }.filter { it in filter.accounts }.toSet()
    // An empty pick would ask for every account.
    if (picked.isEmpty() && filter.accounts.isNotEmpty()) return null
    val held = accounts.filter { picked.isEmpty() || AccountId(it.id) in picked }.map { it.currency }.distinct()
    // As the web: one currency is shown as it is, several in the one asked for when the workspace holds it.
    val currency = held.singleOrNull() ?: filter.currency?.takeIf { target -> accounts.any { it.currency == target } } ?: default
    val span = if (chart is Chart.SixMonths) checkNotNull(Span.sixMonths(period, today)) else Span.of(period)

    fun request(endpoint: Endpoint) = StatisticsRequest(endpoint, span, currency, picked)

    fun cashFlow(granularity: Granularity, transfers: Boolean) =
        request(Endpoint.CASH_FLOW).copy(granularity = granularity, includeTransfers = transfers)

    val transfers = StatisticsFilter(picked).countsTransfers
    val request = when (chart) {
        is Chart.CashFlow, is Chart.SixMonths -> cashFlow(Granularity.MONTH, transfers)

        // Core's limit is 2,000 buckets: a year of days at most.
        is Chart.Days -> cashFlow(Granularity.DAY, transfers = false)

        is Chart.Balance -> request(Endpoint.SERIES).copy(
            granularity = if (period is Period.Dated) Granularity.DAY else Granularity.MONTH,
        )

        is Chart.Categories -> request(Endpoint.CATEGORIES).copy(kind = chart.kind)

        // Every account in its own currency: the filter is applied to the rows.
        is Chart.Accounts -> StatisticsRequest(Endpoint.ACCOUNTS, span, default)

        is Chart.Weekdays -> request(Endpoint.WEEKDAYS)
    }
    return Asking(request, bounds.from, bounds.to, held.size == 1, picked)
}

private fun Span.period(): Period.Dated? = (this as? Span.Days)?.let { days ->
    listOf(Period.Month(days.first.yearMonth), Period.Year(days.first.year))
        .firstOrNull { it.first == days.first && it.last == days.last }
}

// The latest month or year whose cash flow is held under this filter; a month goes before its year.
internal fun LocalDatabase.lastHeld(
    workspace: String,
    filter: StatisticsFilter,
    today: LocalDate
): Period.Dated? = heldStatistics(workspace)
    .map { it.request }
    .filter { it.endpoint == Endpoint.CASH_FLOW && it.granularity == Granularity.MONTH }
    .mapNotNull { held ->
        held.span.period()?.takeIf { asking(workspace, Chart.CashFlow(it), filter, today)?.request == held }
    }
    .maxWithOrNull(compareBy<Period.Dated>({ it.first.year }, { it is Period.Month }, { it.first }))
