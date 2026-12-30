package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.statistics.AccountStatisticsActions
import com.github.melancholic.fintrace.feature.statistics.AccountStatisticsContent
import com.github.melancholic.fintrace.feature.statistics.AccountStatisticsState
import com.github.melancholic.fintrace.feature.statistics.StatisticsPick
import com.github.melancholic.fintrace.feature.statistics.accountsOf
import com.github.melancholic.fintrace.feature.statistics.currencyCard
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

@PreviewLightDark
@Composable
private fun AllAccounts() = Accounts(Scenario.STATISTICS)

@PreviewFontScale
@Composable
private fun OlderCoreAccounts() = Accounts(Scenario.STATISTICS_OLDER_CORE)

@PreviewLightDark
@Composable
private fun AccountsWithoutRate() = Accounts(Scenario.STATISTICS_NO_RATE)

@Composable
private fun Accounts(scenario: Scenario) = Preview(
    scenario,
    read = { workspace ->
        val period = Period.Month(YearMonth(2027, 1))
        val filter = StatisticsFilter()
        val accounts = ledger.accounts(workspace).first()
        val currency = ledger.openWorkspace().first()!!.defaultCurrency
        val card = accountsOf(statistics.accounts(workspace, period, filter).first()!!.value, accounts)
        AccountStatisticsState(
            StatisticsPick(workspace, period, filter, clock.today.value, accounts.filterNot { it.pending }, currency),
            card,
            currencyCard(statistics.balance(workspace, period, filter).first()!!.value, card.rows.size),
        )
    },
    page = { AccountStatisticsContent(it, AccountStatisticsActions({}, {}, {}, {})) },
)
