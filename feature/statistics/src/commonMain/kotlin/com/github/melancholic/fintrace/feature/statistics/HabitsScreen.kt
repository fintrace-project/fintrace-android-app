package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.WeekdayAverages
import com.github.melancholic.fintrace.core.ui.CentsText
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.dayHeading
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.by_weekday
import com.github.melancholic.fintrace.feature.statistics.resources.habits
import com.github.melancholic.fintrace.feature.statistics.resources.habits_average
import com.github.melancholic.fintrace.feature.statistics.resources.habits_clear
import com.github.melancholic.fintrace.feature.statistics.resources.habits_slide
import com.github.melancholic.fintrace.feature.statistics.resources.habits_spending_days
import com.github.melancholic.fintrace.feature.statistics.resources.habits_tap
import com.github.melancholic.fintrace.feature.statistics.resources.not_held_card
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_after
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_before
import com.github.melancholic.fintrace.feature.statistics.resources.statistics_loading
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private val MONTH_HEIGHT = 340.dp

class HabitsActions(
    val back: () -> Unit,
    val year: (Int) -> Unit,
    val period: (Period) -> Unit,
    val filter: (StatisticsFilter) -> Unit,
    val refresh: () -> Unit,
)

// The fill of a day of [level] 1 to 4; the darkest still carries its number at 4.5:1.
internal fun shade(
    level: Int,
    negative: Color,
    card: Color
): Color {
    val strength = when (level) {
        1 -> 0.18f
        2 -> 0.34f
        3 -> 0.54f
        else -> 0.82f
    }
    return negative.copy(alpha = strength).compositeOver(card)
}

// [pickOwner] as StatisticsScreen's: the two share one period and filter.
@Composable
fun HabitsScreen(pickOwner: ViewModelStoreOwner, onBack: () -> Unit) {
    val picking = koinViewModel<StatisticsPickViewModel>(viewModelStoreOwner = pickOwner)
    val model = koinViewModel<HabitsViewModel>()
    val pick by picking.state.collectAsStateWithLifecycle()
    LaunchedEffect(pick) { model.show(pick) }
    val state by model.state.collectAsStateWithLifecycle()
    HabitsContent(state, HabitsActions(onBack, model::showYear, picking::show, picking::choose, model::refresh))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitsContent(state: HabitsState?, actions: HabitsActions) {
    PageScaffold(stringResource(Res.string.habits), onBack = actions.back) { insets ->
        if (state == null) return@PageScaffold
        PullToRefreshBox(state.refreshing, actions.refresh, Modifier.fillMaxSize().padding(insets)) {
            val instead = state.instead
            val nothing = state.noEntries
            when {
                instead != null -> InsteadPage(instead, state.pick, actions.period, actions.filter, actions.refresh)

                nothing != null -> UnderPickers(
                    state.pick,
                    actions.period,
                    actions.filter,
                    header = { HabitsNotes(state) },
                ) { NothingPage(state.pick.period, nothing, it) }

                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PickControls(state.pick, actions.period, actions.filter)
                    HabitsNotes(state)
                    val noRate = state.noRate
                    if (noRate != null) {
                        NoRateCard(state.pick, noRate, actions.filter)
                    } else {
                        SpendingCard(state, actions.year)
                        AverageWeekdaysCard(state.weekdays, state.stopped != null)
                    }
                }
            }
        }
    }
}

@Composable
private fun HabitsNotes(state: HabitsState) {
    Notes(
        state.age,
        state.pick.today,
        state.withoutPending,
        state.withoutRate.takeIf { state.noRate == null }.orEmpty(),
        state.stopped?.takeIf { it != Stopped.Offline && (state.spending == null || state.weekdays == null) },
    )
}

@Composable
private fun SpendingCard(state: HabitsState, onYear: (Int) -> Unit) {
    val title = stringResource(Res.string.habits_spending_days)
    val allTime = state.pick.period is Period.AllTime
    val spending = state.spending
    // Of all time the card stays without its answer: the arrows are on it.
    if (spending == null && !allTime) return Absent(title, MONTH_HEIGHT, state.stopped != null)
    StatisticsCard(title) {
        if (allTime) Years(state, onYear)
        if (spending == null) {
            Missing(title, MONTH_HEIGHT, state.stopped != null)
        } else {
            Heatmap(spending, state.daysOf, state.pick.filter, state.pick.today)
        }
    }
}

@Composable
private fun Missing(
    title: String,
    height: Dp,
    ended: Boolean
) {
    if (ended) {
        Text(stringResource(Res.string.not_held_card), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val loading = stringResource(Res.string.statistics_loading, title)
    Box(Modifier.fillMaxWidth().height(height).testTag(PLACEHOLDER).semantics { contentDescription = loading })
}

@Composable
private fun Years(state: HabitsState, onYear: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Arrow(
            stringResource(Res.string.pick_year_before),
            forward = false,
            onClick = state.earlier?.let { { onYear(it.year) } },
        )
        Text(
            periodName(state.daysOf),
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Arrow(
            stringResource(Res.string.pick_year_after),
            forward = true,
            onClick = state.later?.let { { onYear(it.year) } },
        )
    }
}

@Composable
private fun Heatmap(
    spending: Spending,
    daysOf: Period.Dated,
    filter: StatisticsFilter,
    today: LocalDate
) {
    var picked by rememberSaveable(daysOf, filter) { mutableStateOf<String?>(null) }
    val day = picked?.let(LocalDate::parse)?.let { date -> spending.days.find { it.date == date } }
    val year = daysOf is Period.Year
    PickedDay(day, spending.currency, today, stringResource(if (year) Res.string.habits_slide else Res.string.habits_tap))
    val onPick: (LocalDate) -> Unit = { picked = it.toString() }
    if (year) {
        YearGrid(spending, day?.date, today, onPick)
    } else {
        MonthGrid(spending, day?.date, today, onPick)
    }
    SpendingLegend(spending)
    if (day != null) {
        TextButton({ picked = null }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(Res.string.habits_clear))
        }
    }
}

// The room for a day is kept under the hint: the grid must not move under the finger.
@Composable
private fun PickedDay(
    day: SpendingDay?,
    currency: String,
    today: LocalDate,
    hint: String
) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall
    Box(contentAlignment = Alignment.CenterStart) {
        if (day == null) {
            Column(Modifier.alpha(0f).clearAndSetSemantics {}) {
                Text(" ", style = small)
                Figure(Amount(0), currency, Color.Unspecified, large = true)
            }
            Text(hint, color = soft, style = small)
        } else {
            Column(Modifier.semantics(mergeDescendants = true) {}) {
                Text(dayHeading(day.date, today), color = soft, style = small)
                Figure((day.state as? DayState.Spent)?.amount, currency, Color.Unspecified, large = true)
            }
        }
    }
}

// Core's average day, and the main page's bars against it.
@Composable
private fun AverageWeekdaysCard(averages: WeekdayAverages?, ended: Boolean) {
    val title = stringResource(Res.string.by_weekday)
    if (averages == null) return Absent(title, MONTH_HEIGHT, ended)
    val most = averages.weekdays.filter { it.days > 0 }.mapNotNull { it.average }.maxOrNull()?.takeIf { it > Amount(0) }
    StatisticsCard(title) {
        averages.perDay?.let {
            FlowRow(
                Modifier.semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val style = MaterialTheme.typography.bodySmall
                CentsText(Money(it, averages.currency), style = style.copy(fontWeight = FontWeight.Bold))
                Text(stringResource(Res.string.habits_average), color = MaterialTheme.colorScheme.onSurfaceVariant, style = style)
            }
        }
        WeekdayBars(averages, most)
    }
}
