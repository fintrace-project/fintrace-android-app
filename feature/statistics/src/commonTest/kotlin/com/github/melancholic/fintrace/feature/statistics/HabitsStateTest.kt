package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.YearMonth
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration.Companion.hours

private val JANUARY = Period.Month(YearMonth(2027, 1))
private val FEBRUARY = Period.Month(YearMonth(2027, 2))
private val JULY = Period.Month(YearMonth(2026, 7))
private val TODAY = LocalDate(2027, 2, 3)

// Spending from the first of January on, a day each.
private fun spent(vararg amounts: Long?) = DailySpending(
    "EUR",
    emptyList(),
    amounts.mapIndexed { index, amount ->
        DailySpending.Day(LocalDate(2027, 1, 1).plus(DatePeriod(days = index)), amount?.let(::Amount))
    },
)

private fun levels(vararg amounts: Long) = spendingDays(JANUARY, spent(*amounts.toTypedArray()), TODAY)
    .take(amounts.size)
    .map { (it.state as DayState.Spent).level }

private suspend fun FakeWorld.read(period: Period): Pair<StatisticsPick, List<Account>> {
    val workspace = assertNotNull(ledger.openWorkspace().first())
    val accounts = ledger.accounts(workspace.id).first()
    return StatisticsPick(
        workspace.id,
        period,
        StatisticsFilter(),
        clock.today.value,
        accounts,
        workspace.defaultCurrency,
    ) to accounts
}

private suspend fun FakeWorld.answers(pick: StatisticsPick, daysOf: Period.Dated) = HabitsAnswers(
    statistics.days(pick.workspace, daysOf, pick.filter).first(),
    statistics.weekdays(pick.workspace, pick.period, pick.filter).first(),
    statistics.cashFlow(pick.workspace, pick.period, pick.filter).first(),
    statistics.cashFlow(pick.workspace, Period.AllTime, pick.filter).first(),
)

class HabitsStateTest {
    @Test
    fun `of all time the latest year is shown, unless an earlier one is asked for`() {
        assertEquals(2027, shownYear(null, TODAY, first = null))
        assertEquals(2025, shownYear(2025, TODAY, first = null))
        assertEquals(2027, shownYear(2030, TODAY, first = null))
        assertEquals(2026, shownYear(2024, TODAY, first = 2026))
    }

    @Test
    fun `days are shaded by the quartiles of those with spending`() {
        assertEquals(listOf(0, 1, 1, 2, 2, 3, 3, 4, 4), levels(0, 1, 2, 3, 4, 5, 6, 7, 8))
    }

    @Test
    fun `one large day leaves the rest their own shades`() {
        assertEquals(listOf(1, 2, 3, 4), levels(10, 20, 30, 1_000_000))
    }

    @Test
    fun `a single day of spending, or all alike, take the palest shade, and none none`() {
        assertEquals(listOf(0, 1, 0), levels(0, 500, 0))
        assertEquals(listOf(1, 1, 1), levels(5, 5, 5))
        assertEquals(listOf(0, 0), levels(0, 0))
    }

    @Test
    fun `every day of the period is there, told apart by what is known of it`() {
        val days = spendingDays(
            FEBRUARY,
            DailySpending(
                "EUR",
                emptyList(),
                listOf(
                    DailySpending.Day(LocalDate(2027, 2, 1), null),
                    DailySpending.Day(LocalDate(2027, 2, 2), Amount(0)),
                )
            ),
            TODAY
        )

        assertEquals(28, days.size)
        assertEquals(DayState.NoRate, days[0].state)
        assertEquals(DayState.Spent(Amount(0), 0), days[1].state)
        assertEquals(DayState.NotHeld, days[2].state)
        assertEquals(DayState.NotCome, days[3].state)
    }

    @Test
    fun `the arrows are of all time alone, and stop at the first and the latest year`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val (pick, accounts) = world.read(Period.AllTime)
        val answers = world.answers(pick, Period.Year(2027))

        val latest = habitsState(pick, answers, accounts, year = 2027)
        val first = habitsState(pick, answers, accounts, year = 2026)

        assertEquals(Period.Year(2026), latest.earlier)
        assertNull(latest.later)
        assertNull(first.earlier)
        assertEquals(Period.Year(2027), first.later)
        assertEquals(Period.Year(2026), first.daysOf)

        val (month, _) = world.read(JANUARY)
        val state = habitsState(month, world.answers(month, JANUARY), accounts)
        assertNull(state.earlier)
        assertNull(state.later)
        assertEquals(JANUARY, state.daysOf)
    }

    @Test
    fun `a period with no entries says so, on an answer no pull has overtaken`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val (pick, accounts) = world.read(JULY)
        val answers = world.answers(pick, JULY)
        val at = assertNotNull(answers.cashFlow).at

        val fresh = habitsState(pick, answers, accounts, pulledAt = at)
        val stale = habitsState(pick, answers, accounts, pulledAt = at + 1.hours)

        assertEquals(YearMonth(2026, 8), assertNotNull(fresh.noEntries).firstEntries)
        assertNull(stale.noEntries)
    }

    @Test
    fun `without a rate for anything the accounts' currencies are offered`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS_NO_RATE)
        val (pick, accounts) = world.read(JANUARY)

        val state = habitsState(pick, world.answers(pick, JANUARY), accounts)

        assertEquals(listOf("EUR", "USD"), state.noRate)
    }

    @Test
    fun `the page is missing only with neither answer, and one is enough`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val (pick, accounts) = world.read(JANUARY)
        val held = world.answers(pick, JANUARY)

        val none = habitsState(pick, HabitsAnswers(null, null), accounts, stopped = Stopped.Offline)
        val one = habitsState(pick, HabitsAnswers(null, held.weekdays), accounts, stopped = Stopped.Offline)

        assertEquals(Instead.NotHeld(Stopped.Offline, null), none.instead)
        assertNull(one.instead)
    }

    @Test
    fun `an earlier year of all time that is not held keeps the arrows`() = runTest {
        val world = FakeWorld(Scenario.STATISTICS)
        val (pick, accounts) = world.read(Period.AllTime)

        val state = habitsState(pick, HabitsAnswers(null, null), accounts, year = 2026, stopped = Stopped.Offline)

        assertNull(state.instead)
        assertEquals(Period.Year(2027), state.later)
    }
}
