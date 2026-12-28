package com.github.melancholic.fintrace.composeapp

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.github.melancholic.fintrace.core.ui.StatusTarget
import com.github.melancholic.fintrace.feature.manage.WorkspacesSheet
import org.koin.compose.viewmodel.koinViewModel

// The bars around a tab's page; every other page is a full screen of its own.
@Composable
internal fun Shell(start: Start) {
    val navigation = rememberNavController()
    val entry by navigation.currentBackStackEntryAsState()
    val tab = entry?.destination?.tab
    NavigationBackHandler(
        rememberNavigationEventState(NavigationEventInfo.None),
        isBackEnabled = tab != null && tab != Tab.OVERVIEW && entry?.destination?.hasRoute(tab.first::class) == true,
        onBackCompleted = { tab?.let { navigation.open(Tab.OVERVIEW, from = it) } },
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        topBar = { if (tab != null) TabTopBar(navigation) },
        bottomBar = { if (tab != null) TabBottomBar(tab, navigation) },
    ) { bars ->
        Pages(navigation, start, Modifier.padding(bars).consumeWindowInsets(bars), onTab = navigation::openFirst)
    }
}

@Composable
private fun TabTopBar(navigation: NavController) {
    val shell = koinViewModel<ShellViewModel>()
    val workspace by shell.workspace.collectAsStateWithLifecycle()
    val sync by shell.sync.collectAsStateWithLifecycle()
    val progress by shell.progress.collectAsStateWithLifecycle()
    var switching by rememberSaveable { mutableStateOf(false) }
    WorkspaceBar(
        workspace = workspace,
        sync = sync,
        progress = progress,
        settled = { navigation.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED },
        onWorkspaces = { switching = true },
        onCategories = { navigation.navigate(CategoriesRoute) },
        onRefused = { navigation.navigate(RefusedRoute) },
        onSettings = { navigation.navigate(SettingsRoute) },
        onStatus = { navigation.navigate(routeOf(it)) },
    )
    if (switching) {
        WorkspacesSheet(
            onDismiss = { switching = false },
            onAdd = { navigation.openForm(NewWorkspaceRoute) },
            onImport = { navigation.navigate(ImportRoute(it.value)) },
        )
    }
}

@Composable
private fun TabBottomBar(tab: Tab, navigation: NavController) {
    val add by koinViewModel<ShellViewModel>().add.collectAsStateWithLifecycle()
    val entry by navigation.currentBackStackEntryAsState()
    TabBar(
        selected = tab,
        canAdd = add != null,
        onTab = { navigation.open(it, from = tab) },
        onAdd = {
            // From an account's page the form opens on that account.
            val account = entry?.takeIf { it.destination.hasRoute(AccountRoute::class) }?.toRoute<AccountRoute>()?.accountId
            navigation.openForm(if (add == AddTarget.ACCOUNT) AccountFormRoute() else EntryFormRoute(accountId = account))
        },
    )
}

private val NavDestination.tab: Tab?
    get() = Tab.entries.find { tab -> hierarchy.any { it.hasRoute(tab.graph::class) } }

// A link to a tab, from the overview: its first page, not the one last left there.
private fun NavController.openFirst(tab: Tab) {
    open(tab, from = Tab.OVERVIEW)
    popBackStack(tab.first, inclusive = false)
}

// The tab left behind keeps its pages; the open one, tapped again, goes back to its first.
private fun NavController.open(tab: Tab, from: Tab) {
    if (tab == from) {
        popBackStack(tab.first, inclusive = false)
        return
    }
    navigate(tab.graph) {
        popUpTo(graph.id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

internal fun routeOf(target: StatusTarget): Any = when (target) {
    StatusTarget.SIGN_IN -> WelcomeRoute(signIn = true)
    StatusTarget.CONNECTION -> ConnectionRoute
    StatusTarget.CLOCK -> SettingsRoute
    StatusTarget.REFUSED -> RefusedRoute
}
