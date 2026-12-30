package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import kotlinx.datetime.LocalDate

// What every statistics page is read for.
data class StatisticsPick(
    val workspace: WorkspaceId,
    val period: Period,
    val filter: StatisticsFilter,
    val today: LocalDate,
    val accounts: List<Account>, // those that can be picked, the archived last
    val defaultCurrency: String,
) {
    val previous: Period.Dated? get() = (period as? Period.Dated)?.previous()

    val next: Period.Dated? get() = (period as? Period.Dated)?.next(today)

    // Empty with a filter that names accounts: all of them are gone.
    val picked: List<Account> get() = accounts.filter { it.id in filter.accounts }

    // What figures of several currencies are in, chosen the way core:data does it.
    val currency: String
        get() = filter.currency?.takeIf { chosen -> accounts.any { it.currency == chosen } } ?: defaultCurrency
}

// Whether an entry still queued is missing from the picked accounts' figures.
internal fun StatisticsPick.withoutPending(all: List<Account>): Boolean =
    all.any { (filter.accounts.isEmpty() || it.id in filter.accounts) && it.balance.waiting > 0 }

// What to offer instead where nothing has a rate: the accounts of one currency.
internal val StatisticsPick.accountCurrencies: List<String>
    get() = accounts.map { it.currency }.distinct().sorted()

// The workspace's own first. Empty where the picked accounts share a currency, which core:data then uses.
internal fun currencyChoices(
    accounts: List<Account>,
    picked: Set<AccountId>,
    default: String
): List<String> {
    val counted = accounts.filter { picked.isEmpty() || it.id in picked }.map { it.currency }.distinct()
    if (counted.size < 2) return emptyList()
    return (listOf(default) + accounts.map { it.currency }.sorted()).distinct()
}
