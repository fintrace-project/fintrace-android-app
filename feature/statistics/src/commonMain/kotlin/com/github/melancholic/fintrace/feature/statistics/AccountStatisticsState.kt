package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.BalanceHistory
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Stopped

data class CurrencyRow(
    val total: Money, // in its own currency
    val share: Ratio?, // null: none is shown
    val noRate: Boolean,
)

data class CurrencyCard(
    val rows: List<CurrencyRow>, // none: the card would only repeat the list above it
    val converted: Boolean, // a share came through an exchange rate
)

data class AccountStatisticsState(
    val pick: StatisticsPick,
    val accounts: AccountsCard?, // null: no answer
    val currencies: CurrencyCard?, // null: no answer
    val withoutRate: List<String> = emptyList(),
    val age: Age? = null,
    val withoutPending: Boolean = false,
    val refreshing: Boolean = false,
    val stopped: Stopped? = null, // as StatisticsState's
    val instead: Instead? = null,
    val noEntries: NoEntries? = null, // only with no money either: there is nothing to list
)

// [accountCount] is how many the list above shows; null while there is no list.
fun currencyCard(history: BalanceHistory, accountCount: Int?): CurrencyCard {
    val single = history.byCurrency.size == 1
    val rows = history.byCurrency.map {
        // One currency is all of the whole, which says nothing.
        val share = it.ratio.takeUnless { _ -> single }
        CurrencyRow(it.total, share, noRate = it.ratio == null && it.total.currency in history.withoutRate)
    }
    return CurrencyCard(
        rows.takeUnless { single && accountCount == 1 }.orEmpty(),
        converted = rows.any { it.share != null && it.total.currency != history.currency },
    )
}
