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
    return Totals(
        byCurrency = totals.byCurrency.map { Money(Amount(it.total.toTenThousandths()), it.currency) },
        converted = totals.converted?.let { Money(Amount(it.total.toTenThousandths()), it.currency) },
        ratesAsOf = totals.converted?.ratesAsOf,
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
