package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.formatRatio
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_all
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_back_to
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_no_income
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_nothing_in
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_of_category
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_of_expenses
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_of_income
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_open
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_own
import com.github.melancholic.fintrace.feature.statistics.resources.category_statistics_title
import com.github.melancholic.fintrace.feature.statistics.resources.expenses
import com.github.melancholic.fintrace.feature.statistics.resources.income
import com.github.melancholic.fintrace.feature.statistics.resources.top_expenses_none
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

private val CHEVRON = 18.dp

class CategoryStatisticsActions(
    val back: () -> Unit,
    val kind: (Kind) -> Unit,
    val open: (CategoryId) -> Unit,
    val up: () -> Unit,
    val period: (Period) -> Unit,
    val filter: (StatisticsFilter) -> Unit,
    val refresh: () -> Unit,
)

// [pickOwner] as StatisticsScreen's: the two share one period and filter.
@Composable
fun CategoryStatisticsScreen(pickOwner: ViewModelStoreOwner, onBack: () -> Unit) {
    val picking = koinViewModel<StatisticsPickViewModel>(viewModelStoreOwner = pickOwner)
    val model = koinViewModel<CategoryStatisticsViewModel>()
    val pick by picking.state.collectAsStateWithLifecycle()
    LaunchedEffect(pick) { model.show(pick) }
    val state by model.state.collectAsStateWithLifecycle()
    NavigationBackHandler(
        rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = state?.level != null,
        onBackCompleted = model::up,
    )
    CategoryStatisticsContent(
        state,
        CategoryStatisticsActions(onBack, model::choose, model::open, model::up, picking::show, picking::choose, model::refresh),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CategoryStatisticsContent(state: CategoryStatisticsState?, actions: CategoryStatisticsActions) {
    val level = state?.level
    PageScaffold(
        level?.name ?: stringResource(Res.string.category_statistics_title),
        onBack = if (level == null) actions.back else actions.up,
    ) { insets ->
        if (state == null) return@PageScaffold
        // Each level starts at its top.
        val scroll = rememberSaveable(state.kind, level?.id?.value, saver = ScrollState.Saver) { ScrollState(0) }
        PullToRefreshBox(state.refreshing, actions.refresh, Modifier.fillMaxSize().padding(insets)) {
            val kinds: @Composable () -> Unit = { if (level == null) Kinds(state.kind, actions.kind) }
            val instead = state.instead
            if (instead != null) {
                InsteadPage(instead, state.pick, actions.period, actions.filter, actions.refresh, kinds)
                return@PullToRefreshBox
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll)
                    .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PickControls(state.pick, actions.period, actions.filter)
                val noRate = state.noRate
                Notes(state.age, state.pick.today, state.withoutPending, state.withoutRate.takeIf { noRate == null }.orEmpty())
                kinds()
                val figures = state.figures
                when {
                    noRate != null -> NoRateCard(state.pick, noRate, actions.filter)

                    figures == null ->
                        Absent(level?.name ?: stringResource(Res.string.category_statistics_title), 280.dp, ended = false)

                    else -> LevelCard(state.kind, level, figures, actions)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Kinds(chosen: Kind, onKind: (Kind) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.height(IntrinsicSize.Min)) {
        listOf(Kind.EXPENSE, Kind.INCOME).forEachIndexed { index, kind ->
            SegmentedButton(
                selected = kind == chosen,
                onClick = { onKind(kind) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                modifier = Modifier.heightIn(min = 48.dp).fillMaxHeight(),
                icon = {},
                label = { Text(stringResource(if (kind == Kind.EXPENSE) Res.string.expenses else Res.string.income)) },
            )
        }
    }
}

@Composable
private fun LevelCard(
    kind: Kind,
    level: OpenCategory?,
    figures: LevelFigures,
    actions: CategoryStatisticsActions,
) {
    StatisticsCard {
        if (figures.empty) {
            Nothing(kind, level, actions.up)
            return@StatisticsCard
        }
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Figure(figures.total, figures.currency, MaterialTheme.colorScheme.onSurface, large = true)
            figures.ratio?.let { ratio ->
                val share = formatRatio(ratio)
                val text = when {
                    level?.parentName != null ->
                        stringResource(Res.string.category_statistics_of_category, share, level.parentName)

                    kind == Kind.EXPENSE -> stringResource(Res.string.category_statistics_of_expenses, share)

                    else -> stringResource(Res.string.category_statistics_of_income, share)
                }
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
        // The amounts stay in one column where only some rows open.
        val anyOpens = figures.rows.any { it.opens }
        val shareWidth = shareWidth(figures.rows.map { it.line })
        figures.rows.forEach { row ->
            CategoryLine(row, figures.currency, shareWidth, anyOpens, actions.open)
        }
    }
}

@Composable
private fun CategoryLine(
    row: LevelRow,
    currency: String,
    shareWidth: Dp,
    anyOpens: Boolean,
    onOpen: (CategoryId) -> Unit,
) {
    val label = if (row.own) stringResource(Res.string.category_statistics_own, row.line.name) else row.line.name
    val open = stringResource(Res.string.category_statistics_open)
    val tap = if (row.opens) {
        Modifier.clickable(onClickLabel = open, role = Role.Button) { onOpen(row.line.id) }
    } else {
        Modifier.semantics(mergeDescendants = true) {}
    }
    Row(Modifier.fillMaxWidth().then(tap).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { ExpenseLine(row.line, currency, shareWidth, label) }
        if (anyOpens) {
            Spacer(Modifier.width(4.dp))
            if (row.opens) {
                Icon(
                    painterResource(FintraceIcons.chevronRight),
                    contentDescription = null,
                    Modifier.size(CHEVRON),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.size(CHEVRON))
            }
        }
    }
}

@Composable
private fun Nothing(
    kind: Kind,
    level: OpenCategory?,
    onUp: () -> Unit
) {
    val words = when {
        level != null -> stringResource(Res.string.category_statistics_nothing_in, level.name)
        kind == Kind.EXPENSE -> stringResource(Res.string.top_expenses_none)
        else -> stringResource(Res.string.category_statistics_no_income)
    }
    Text(words, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (level != null) {
        TextButton(onUp, Modifier.heightIn(min = 48.dp)) {
            Text(
                level.parentName?.let { stringResource(Res.string.category_statistics_back_to, it) }
                    ?: stringResource(Res.string.category_statistics_all),
            )
        }
    }
}
