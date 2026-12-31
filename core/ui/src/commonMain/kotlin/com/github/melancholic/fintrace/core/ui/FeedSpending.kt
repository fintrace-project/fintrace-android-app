package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Chart
import com.github.melancholic.fintrace.core.domain.DailySpending
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Fetched
import com.github.melancholic.fintrace.core.domain.Ledger
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.PhoneClock
import com.github.melancholic.fintrace.core.domain.Statistics
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.Workspace
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.yearMonth
import kotlin.time.Instant

// What was spent on each day a feed shows, as Core last said it: nothing is added up here.
class FeedSpending(
    private val ledger: Ledger,
    private val statistics: Statistics,
    private val sync: Sync,
    private val clock: PhoneClock,
) {
    private val months = MutableStateFlow<Set<Period.Month>>(emptySet())

    fun show(items: List<FeedItem>) {
        months.value = items.filterNot { it.planned }.map { Period.Month(it.at.day.yearMonth) }.toSet()
    }

    // Asks Core for the months shown while it is collected. A day without a figure is left out.
    @OptIn(ExperimentalCoroutinesApi::class)
    fun days(workspace: Workspace, filter: StatisticsFilter = StatisticsFilter()): Flow<Map<LocalDate, List<Money>>> = channelFlow {
        launch {
            combine(months, clock.today, ::Pair).collectLatest { (shown, _) ->
                if (shown.isNotEmpty()) untilFetched { statistics.refresh(workspace.id, filter, shown.map(Chart::Days).toSet()) }
            }
        }
        val answers = months.flatMapLatest { shown ->
            if (shown.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(shown.map { statistics.days(workspace.id, it, filter) }) { it.toList() }
            }
        }
        combine(answers, ledger.changedDays(workspace.id)) { all, changed -> spentByDay(all, changed, workspace.pulledAt) }
            .collect { send(it) }
    }

    // Again after each pass: one that ended means Core may be reached.
    private suspend fun untilFetched(ask: suspend () -> Stopped?) {
        do {
            // Taken before asking: a pass may end while Core is being asked.
            val passed = sync.state.value.lastPassAt
            val why = ask()
            if (why != null) sync.state.first { it.lastPassAt != passed }
        } while (why != null)
    }
}

// No figure rather than one the entries under it contradict: none from before the last pull, nor for a day changed here.
internal fun spentByDay(
    answers: List<Fetched<DailySpending>?>,
    changed: Set<LocalDate>,
    pulledAt: Instant?,
): Map<LocalDate, List<Money>> = answers
    .filterNotNull()
    .filter { pulledAt == null || it.at >= pulledAt }
    .flatMap { answer -> answer.value.days.filter { it.day !in changed }.map { it.day to it.figures(answer.value.currency) } }
    .filter { (_, spent) -> spent.isNotEmpty() }
    .toMap()

// The converted one, or each currency's own: a converted one that leaves money out would read as the whole.
private fun DailySpending.Day.figures(currency: String): List<Money> = apart
    .ifEmpty { listOfNotNull(spent?.let { Money(it, currency) }) }
    .filter { it.amount != Amount(0) }
