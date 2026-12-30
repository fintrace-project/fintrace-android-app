package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.AccountBalances
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

// The main page's card, now that "All" leads to a page with every account.
class MainAccountsCardTest {
    private suspend fun card(archivedFirst: Int, count: Int): AccountsCard {
        val world = FakeWorld(Scenario.MANY_ACCOUNTS)
        val workspace = world.ledger.openWorkspace().first()!!
        val accounts = world.ledger.accounts(workspace.id).first().take(count)
            .mapIndexed { index, account -> account.copy(archived = index < archivedFirst) }
        val balances = AccountBalances(
            world.clock.today.value,
            accounts.map { AccountBalances.Row(it.id, Money(it.balance.amount, it.currency), null) },
        )
        val pick = StatisticsPick(
            workspace.id,
            Period.Month(YearMonth(2027, 1)),
            StatisticsFilter(),
            world.clock.today.value,
            accounts,
            workspace.defaultCurrency,
        )
        val answers = HeldAnswers(null, null, null, null, Fetched(balances, Instant.fromEpochSeconds(0)), null)
        return statisticsState(pick, answers, world.ledger.categories(workspace.id).first(), accounts).accounts!!
    }

    @Test
    fun `a long list is cut to five, the unarchived first`() = runTest {
        val rows = card(archivedFirst = 2, count = 8).rows

        assertEquals(5, rows.size)
        assertEquals(List(5) { false }, rows.map { it.archived })
    }

    @Test
    fun `archived accounts fill what the others leave, and a short list is whole`() = runTest {
        assertEquals(listOf(false, false, false, true, true), card(archivedFirst = 4, count = 7).rows.map { it.archived })
        assertEquals(3, card(archivedFirst = 0, count = 3).rows.size)
    }
}
