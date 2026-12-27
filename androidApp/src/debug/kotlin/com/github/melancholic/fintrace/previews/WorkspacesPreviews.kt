package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.manage.ListStage
import com.github.melancholic.fintrace.feature.manage.RowNote
import com.github.melancholic.fintrace.feature.manage.WorkspaceRow
import com.github.melancholic.fintrace.feature.manage.WorkspacesActions
import com.github.melancholic.fintrace.feature.manage.WorkspacesContent
import com.github.melancholic.fintrace.feature.manage.WorkspacesSheetContent
import com.github.melancholic.fintrace.feature.manage.WorkspacesState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.PreviewContextConfigurationEffect

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Rows() = Page(Scenario.WORKSPACES)

@PreviewLightDark
@Composable
private fun Syncing() = Page(Scenario.SYNCING)

@PreviewLightDark
@Composable
private fun Unlisted() = Page(Scenario.UNLISTED_OFFLINE, WorkspacesState.Unlisted(ListStage.OFFLINE))

@PreviewLightDark
@Composable
private fun NoWorkspaces() = Page(Scenario.NO_WORKSPACES, WorkspacesState.None)

@PreviewLightDark
@Composable
private fun Sheet() = FintraceTheme {
    WorkspacesSheetContent(listedOf(Scenario.ORDINARY), onOpen = {})
}

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun Page(scenario: Scenario, state: WorkspacesState? = null) {
    PreviewContextConfigurationEffect()
    val sync = remember(scenario) { FakeWorld(scenario).sync.state.value }
    FintraceTheme {
        WorkspacesContent(
            state ?: listedOf(scenario),
            sync,
            sync.pulled,
            WorkspacesActions({}, {}, {}),
            onOpen = {},
            onRetry = {},
        )
    }
}

// The rows as the view model would make them, short of the notes that are its own.
@Composable
private fun listedOf(scenario: Scenario): WorkspacesState.Listed = remember(scenario) {
    runBlocking {
        val ledger = FakeWorld(scenario).ledger
        val open = ledger.openWorkspace().first()?.id
        val rows = ledger.workspaces().first().map { WorkspaceRow(it, noteOf(it), it.id == open) }
        val (archived, live) = rows.partition { it.workspace.status == WorkspaceStatus.ARCHIVED }
        WorkspacesState.Listed(live, archived)
    }
}

private fun noteOf(workspace: Workspace) = RowNote.NOT_ON_PHONE.takeIf { workspace.pulledAt == null }
