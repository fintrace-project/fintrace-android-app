package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreJson
import com.github.melancholic.fintrace.core.api.contract.BalancesByCurrenciesResponse
import com.github.melancholic.fintrace.core.data.db.Cached_answer
import com.github.melancholic.fintrace.core.data.db.LocalDatabase
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.Totals
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.coroutines.flow.Flow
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
) : Statistics {
    override fun totals(workspace: WorkspaceId): Flow<Fetched<Totals>?> = store.watch<Fetched<Totals>?>(null) {
        cachedAnswerQueries.latest(workspace.value, "$TOTALS%").executeAsOneOrNull()?.let {
            // An answer kept by a newer version may not be readable after a downgrade.
            val totals = runCatching { readTotals(it.body) }.getOrNull() ?: return@let null
            Fetched(totals, Instant.fromEpochSeconds(it.fetched_at / 1_000_000))
        }
    }
}
