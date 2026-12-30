package com.github.melancholic.fintrace.composeapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.ui.StatusTarget
import com.github.melancholic.fintrace.feature.accounts.AccountActions
import com.github.melancholic.fintrace.feature.accounts.AccountFormScreen
import com.github.melancholic.fintrace.feature.accounts.AccountScreen
import com.github.melancholic.fintrace.feature.accounts.AccountsScreen
import com.github.melancholic.fintrace.feature.feed.FeedScreen
import com.github.melancholic.fintrace.feature.forms.BalanceScreen
import com.github.melancholic.fintrace.feature.forms.BookRequest
import com.github.melancholic.fintrace.feature.forms.BookSheet
import com.github.melancholic.fintrace.feature.forms.EntryMode
import com.github.melancholic.fintrace.feature.forms.EntryRequest
import com.github.melancholic.fintrace.feature.forms.EntryScreen
import com.github.melancholic.fintrace.feature.manage.CategoriesActions
import com.github.melancholic.fintrace.feature.manage.CategoriesScreen
import com.github.melancholic.fintrace.feature.manage.CategoryFormScreen
import com.github.melancholic.fintrace.feature.manage.CategoryRequest
import com.github.melancholic.fintrace.feature.manage.ImportScreen
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceScreen
import com.github.melancholic.fintrace.feature.manage.RefusedActions
import com.github.melancholic.fintrace.feature.manage.RefusedEdit
import com.github.melancholic.fintrace.feature.manage.RefusedScreen
import com.github.melancholic.fintrace.feature.manage.WorkspacesActions
import com.github.melancholic.fintrace.feature.manage.WorkspacesScreen
import com.github.melancholic.fintrace.feature.overview.OverviewActions
import com.github.melancholic.fintrace.feature.overview.OverviewScreen
import com.github.melancholic.fintrace.feature.settings.ConnectionScreen
import com.github.melancholic.fintrace.feature.settings.SettingsScreen
import com.github.melancholic.fintrace.feature.settings.WelcomeScreen
import com.github.melancholic.fintrace.feature.statistics.AccountStatisticsScreen
import com.github.melancholic.fintrace.feature.statistics.CategoryStatisticsScreen
import com.github.melancholic.fintrace.feature.statistics.HabitsScreen
import com.github.melancholic.fintrace.feature.statistics.MonthStatisticsScreen
import com.github.melancholic.fintrace.feature.statistics.StatisticsLinks
import com.github.melancholic.fintrace.feature.statistics.StatisticsScreen
import org.koin.compose.koinInject

@Composable
internal fun Pages(
    navigation: NavHostController,
    start: Start,
    modifier: Modifier,
    onTab: (Tab) -> Unit,
) {
    // The first page stays: popping it would leave an empty screen.
    val back: () -> Unit = { if (navigation.previousBackStackEntry != null) navigation.popBackStack() }
    val openAccount: (AccountId) -> Unit = { navigation.navigate(AccountRoute(it.value)) }
    val afterSwitch = koinInject<AfterSwitch>()
    NavHost(navigation, startDestination = start.graph, modifier) {
        composable<WelcomeRoute> { entry ->
            WelcomeScreen(
                signInAtOnce = entry.toRoute<WelcomeRoute>().signIn,
                onConnection = { navigation.navigate(ConnectionRoute) },
                onDone = back,
                onBack = back.takeIf { navigation.previousBackStackEntry != null },
            )
        }
        composable<ConnectionRoute> { ConnectionScreen(onBack = back) }
        composable<BrokenCopyRoute> { BrokenCopyPage(onSettings = { navigation.navigate(SettingsRoute) }) }
        composable<WorkspacesRoute> {
            WorkspacesScreen(
                WorkspacesActions(
                    settings = { navigation.navigate(SettingsRoute) },
                    refused = { navigation.navigate(RefusedRoute) },
                    status = { navigation.navigate(routeOf(it)) },
                    add = { navigation.openForm(NewWorkspaceRoute) },
                    importing = { navigation.navigate(ImportRoute(it.value)) },
                ),
            )
        }
        composable<NewWorkspaceRoute> { entry ->
            NewWorkspaceScreen(
                onClose = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
                onSignIn = { navigation.navigate(routeOf(StatusTarget.SIGN_IN)) },
                onRefused = { navigation.navigate(RefusedRoute) },
            )
        }
        composable<ImportRoute> { entry ->
            val close: () -> Unit = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() }
            ImportScreen(
                WorkspaceId(entry.toRoute<ImportRoute>().workspaceId),
                onClose = close,
                onSignIn = { navigation.navigate(routeOf(StatusTarget.SIGN_IN)) },
                onNewWorkspace = {
                    close()
                    navigation.openForm(NewWorkspaceRoute)
                },
                onRefused = { navigation.navigate(RefusedRoute) },
            )
        }

        navigation<OverviewTab>(startDestination = OverviewRoute) {
            composable<OverviewRoute> { OverviewScreen(overviewActions(navigation, onTab)) }
            account(navigation, back)
        }
        navigation<AccountsTab>(startDestination = AccountsRoute) {
            composable<AccountsRoute> {
                AccountsScreen(openAccount, onAdd = { navigation.openForm(AccountFormRoute()) })
            }
            account(navigation, back)
        }
        navigation<OperationsTab>(startDestination = OperationsRoute) {
            composable<OperationsRoute> { FeedScreen(onEntry = { navigation.openForm(editing(it)) }) }
            account(navigation, back)
        }
        navigation<StatisticsTab>(startDestination = StatisticsRoute) {
            composable<StatisticsRoute> { entry ->
                // The tab's graph, so that every statistics page shares one period and filter.
                StatisticsScreen(
                    pickOwner = remember(entry) { navigation.getBackStackEntry(StatisticsTab) },
                    links = StatisticsLinks(
                        categories = { navigation.openForm(CategoryStatisticsRoute) },
                        months = { navigation.openForm(MonthStatisticsRoute) },
                        accounts = { navigation.openForm(AccountStatisticsRoute) },
                        habits = { navigation.openForm(HabitsRoute) },
                    ),
                )
            }
            composable<AccountStatisticsRoute> { entry ->
                AccountStatisticsScreen(
                    pickOwner = remember(entry) { navigation.getBackStackEntry(StatisticsTab) },
                    onBack = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
                )
            }
            composable<MonthStatisticsRoute> { entry ->
                MonthStatisticsScreen(
                    pickOwner = remember(entry) { navigation.getBackStackEntry(StatisticsTab) },
                    onBack = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
                )
            }
            composable<CategoryStatisticsRoute> { entry ->
                CategoryStatisticsScreen(
                    pickOwner = remember(entry) { navigation.getBackStackEntry(StatisticsTab) },
                    onBack = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
                )
            }
            composable<HabitsRoute> { entry ->
                HabitsScreen(
                    pickOwner = remember(entry) { navigation.getBackStackEntry(StatisticsTab) },
                    onBack = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
                )
            }
        }

        entryForm(navigation)
        accountForm(navigation)
        categoryForm(navigation)
        composable<BalanceFormRoute> { entry ->
            val route = entry.toRoute<BalanceFormRoute>()
            val close: () -> Unit = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() }
            BalanceScreen(AccountId(route.accountId), close, route.refused)
        }
        categories(navigation, back)
        composable<RefusedRoute> {
            RefusedScreen(
                RefusedActions(
                    back = back,
                    edit = { navigation.openForm(correcting(it)) },
                    switching = { workspace, edit ->
                        if (edit == null) {
                            afterSwitch.cancel()
                        } else {
                            afterSwitch.show(workspace, listOf(RefusedRoute, correcting(edit)))
                        }
                    },
                ),
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(onConnection = { navigation.navigate(ConnectionRoute) }, onBack = back)
        }
    }
    // After the graph above is set.
    LaunchedEffect(start) { afterSwitch.take(start.workspace).forEach(navigation::navigate) }
}

private fun correcting(edit: RefusedEdit): Any {
    val id = edit.id.seq.toString()
    return when (edit) {
        is RefusedEdit.Entry -> EntryFormRoute(edit.transfer, FormMode.CORRECT, id)
        is RefusedEdit.Account -> AccountFormRoute(FormMode.CORRECT, id)
        is RefusedEdit.Category -> CategoryFormRoute(FormMode.CORRECT, id)
        is RefusedEdit.Balance -> BalanceFormRoute(edit.account.value, edit.id.seq)
    }
}

private fun overviewActions(navigation: NavController, onTab: (Tab) -> Unit) = OverviewActions(
    addAccount = { navigation.openForm(AccountFormRoute()) },
    importHistory = { navigation.navigate(ImportRoute(it.value)) },
    account = { navigation.navigate(AccountRoute(it.value)) },
    allAccounts = { onTab(Tab.ACCOUNTS) },
    allEntries = { onTab(Tab.OPERATIONS) },
    entry = { navigation.openForm(editing(it)) },
)

// An account opens over the tab it was tapped in.
private fun NavGraphBuilder.account(navigation: NavController, back: () -> Unit) {
    composable<AccountRoute> { entry ->
        val account = entry.toRoute<AccountRoute>().accountId
        // Which difference is being booked, and a name of its own for each opening of the sheet.
        var booked by rememberSaveable { mutableStateOf<String?>(null) }
        var opening by rememberSaveable { mutableStateOf("") }
        AccountScreen(
            AccountId(account),
            AccountActions(
                back = back,
                edit = { navigation.openForm(AccountFormRoute(FormMode.EDIT, account)) },
                recordBalance = { navigation.openForm(BalanceFormRoute(account)) },
                refused = { navigation.navigate(RefusedRoute) },
                entry = { navigation.openForm(editing(it, account)) },
                book = {
                    booked = it.value
                    opening = newId()
                },
            ),
        )
        booked?.let {
            BookSheet(BookRequest(AccountId(account), AnchorId(it)), opening, onClose = { booked = null })
        }
    }
}

private fun NavGraphBuilder.entryForm(navigation: NavController) {
    composable<EntryFormRoute> { entry ->
        val route = entry.toRoute<EntryFormRoute>()
        // A second tap on Close must not take the page under the form with it.
        val close: () -> Unit = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() }
        val mode = when (route.mode) {
            FormMode.NEW -> EntryMode.NEW
            FormMode.EDIT -> EntryMode.EDIT
            FormMode.REPEAT -> EntryMode.REPEAT
            FormMode.CORRECT -> EntryMode.CORRECT
        }
        EntryScreen(EntryRequest(route.transfer, mode, route.id, route.accountId), close)
    }
}

private fun NavGraphBuilder.accountForm(navigation: NavController) {
    composable<AccountFormRoute> { entry ->
        val route = entry.toRoute<AccountFormRoute>()
        AccountFormScreen(
            accountId = route.id.takeIf { route.mode == FormMode.EDIT },
            // A second tap on Close must not take the page under the form with it.
            onClose = { if (navigation.currentBackStackEntry == entry) navigation.popBackStack() },
            refused = route.id?.takeIf { route.mode == FormMode.CORRECT }?.toLong(),
        )
    }
}

private fun NavGraphBuilder.categories(navigation: NavController, back: () -> Unit) {
    composable<CategoriesRoute> {
        CategoriesScreen(
            CategoriesActions(
                back = back,
                add = { navigation.openForm(CategoryFormRoute(parentId = it.value)) },
                open = { navigation.openForm(CategoryFormRoute(FormMode.EDIT, it.value)) },
            ),
        )
    }
}

private fun NavGraphBuilder.categoryForm(navigation: NavController) {
    composable<CategoryFormRoute> { entry ->
        val route = entry.toRoute<CategoryFormRoute>()
        fun onTop() = navigation.currentBackStackEntry == entry
        // A form may open another of its kind: a single-top navigation would take this one's place.
        CategoryFormScreen(
            CategoryRequest(
                id = route.id.takeIf { route.mode == FormMode.EDIT },
                parentId = route.parentId,
                refused = route.id?.takeIf { route.mode == FormMode.CORRECT }?.toLong(),
            ),
            onClose = { if (onTop()) navigation.popBackStack() },
            onOpen = { if (onTop()) navigation.navigate(CategoryFormRoute(FormMode.EDIT, it.value)) },
            onAddInside = { if (onTop()) navigation.navigate(CategoryFormRoute(parentId = it.value)) },
        )
    }
}

// Tapped twice, a row or the + still opens one form.
internal fun NavController.openForm(route: Any) = navigate(route) { launchSingleTop = true }

private fun editing(item: FeedItem, account: String? = null): EntryFormRoute = when (item) {
    is Operation -> EntryFormRoute(mode = FormMode.EDIT, id = item.id.value, accountId = account)
    is Transfer -> EntryFormRoute(transfer = true, mode = FormMode.EDIT, id = item.id.value, accountId = account)
    is RecordedBalance -> error("A recorded balance is not edited")
}
