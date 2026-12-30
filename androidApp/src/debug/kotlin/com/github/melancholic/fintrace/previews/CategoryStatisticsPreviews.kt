package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.statistics.CategoryStatisticsActions
import com.github.melancholic.fintrace.feature.statistics.CategoryStatisticsContent
import com.github.melancholic.fintrace.feature.statistics.CategoryStatisticsState
import com.github.melancholic.fintrace.feature.statistics.StatisticsPick
import com.github.melancholic.fintrace.feature.statistics.levelFigures
import com.github.melancholic.fintrace.feature.statistics.openCategory
import kotlinx.coroutines.flow.first
import kotlinx.datetime.YearMonth

@PreviewLightDark
@Composable
private fun Top() = Categories(Scenario.STATISTICS)

@PreviewFontScale
@Composable
private fun InsideFood() = Categories(Scenario.STATISTICS, inside = "Food")

@Composable
private fun Categories(scenario: Scenario, inside: String? = null) = Preview(
    scenario,
    read = { workspace ->
        val period = Period.Month(YearMonth(2027, 1))
        val filter = StatisticsFilter()
        val accounts = ledger.accounts(workspace).first().filterNot { it.pending }
        val currency = ledger.openWorkspace().first()!!.defaultCurrency
        val tree = ledger.categories(workspace).first()
        val level = tree.all.find { it.name == inside }?.id
        val totals = statistics.categories(workspace, period, Kind.EXPENSE, filter).first()!!.value
        CategoryStatisticsState(
            StatisticsPick(workspace, period, filter, clock.today.value, accounts, currency),
            Kind.EXPENSE,
            openCategory(level, tree),
            levelFigures(totals, tree, level),
        )
    },
    page = { CategoryStatisticsContent(it, CategoryStatisticsActions({}, {}, {}, {}, {}, {}, {})) },
)
