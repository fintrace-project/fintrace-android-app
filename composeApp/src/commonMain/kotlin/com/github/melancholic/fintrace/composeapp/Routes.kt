package com.github.melancholic.fintrace.composeapp

import kotlinx.serialization.Serializable

// Arguments are plain strings: Android saves them when it kills the app in the background.

// Outside a workspace
@Serializable
internal data class WelcomeRoute(
    // Opened from the strip: the browser opens without another tap.
    val signIn: Boolean = false
)

@Serializable
internal data object ConnectionRoute

// In place of every page while the local copy cannot be read.
@Serializable
internal data object BrokenCopyRoute

@Serializable
internal data object WorkspacesRoute

@Serializable
internal data object NewWorkspaceRoute

// Into an existing NEW workspace.
@Serializable
internal data class ImportRoute(
    val workspaceId: String
)

// The four tabs
@Serializable
internal data object OverviewRoute

@Serializable
internal data object AccountsRoute

@Serializable
internal data object OperationsRoute

@Serializable
internal data object StatisticsRoute

// Over a tab, with the bar
@Serializable
internal data class AccountRoute(
    val accountId: String
)

@Serializable
internal data object CategoryStatisticsRoute

@Serializable
internal data object MonthStatisticsRoute

@Serializable
internal data object AccountStatisticsRoute

@Serializable
internal data object HabitsRoute

// Full screen, without the bar
@Serializable
internal data class EntryFormRoute(
    val transfer: Boolean = false,
    val mode: FormMode = FormMode.NEW,
    // Of the entry to edit or repeat, or the refused write.
    val id: String? = null,
    val accountId: String? = null,
)

@Serializable
internal data class AccountFormRoute(
    val mode: FormMode = FormMode.NEW,
    val id: String? = null
)

@Serializable
internal data class CategoryFormRoute(
    val mode: FormMode = FormMode.NEW,
    val id: String? = null,
    val parentId: String? = null,
)

@Serializable
internal data class BalanceFormRoute(
    val accountId: String,
    val refused: Long? = null
)

@Serializable
internal data object CategoriesRoute

@Serializable
internal data object RefusedRoute

@Serializable
internal data object SettingsRoute

// CORRECT: a refused write, by its WriteId.
@Serializable
internal enum class FormMode { NEW, EDIT, REPEAT, CORRECT }
