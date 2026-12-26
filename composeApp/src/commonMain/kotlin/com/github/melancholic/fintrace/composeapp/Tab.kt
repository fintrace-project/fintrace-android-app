package com.github.melancholic.fintrace.composeapp

import com.github.melancholic.fintrace.composeapp.resources.Res
import com.github.melancholic.fintrace.composeapp.resources.tab_accounts
import com.github.melancholic.fintrace.composeapp.resources.tab_operations
import com.github.melancholic.fintrace.composeapp.resources.tab_overview
import com.github.melancholic.fintrace.composeapp.resources.tab_statistics
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource

// Each tab is a graph of its own: its back stack is saved under the graph while another tab is open.
@Serializable
internal data object OverviewTab

@Serializable
internal data object AccountsTab

@Serializable
internal data object OperationsTab

@Serializable
internal data object StatisticsTab

internal enum class Tab(
    val graph: Any,
    val first: Any,
    val label: StringResource,
    val icon: DrawableResource,
) {
    OVERVIEW(OverviewTab, OverviewRoute, Res.string.tab_overview, FintraceIcons.layoutDashboard),
    ACCOUNTS(AccountsTab, AccountsRoute, Res.string.tab_accounts, FintraceIcons.wallet),
    OPERATIONS(OperationsTab, OperationsRoute, Res.string.tab_operations, FintraceIcons.list),
    STATISTICS(StatisticsTab, StatisticsRoute, Res.string.tab_statistics, FintraceIcons.chartPie),
}
