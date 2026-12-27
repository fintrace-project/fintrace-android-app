package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacesSheet(onDismiss: () -> Unit) {
    val model = koinViewModel<WorkspacesViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        when (val listed = state) {
            // Its rows are read behind whatever the pull is saving.
            WorkspacesState.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            is WorkspacesState.Listed -> WorkspacesSheetContent(listed) { model.open(it, onDismiss) }

            // Neither is met while a workspace is open.
            is WorkspacesState.Unlisted, WorkspacesState.None -> Unit
        }
    }
}

@Composable
fun WorkspacesSheetContent(state: WorkspacesState.Listed, onOpen: (Workspace) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Text(
            stringResource(Res.string.workspaces_title),
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        HorizontalDivider()
        state.live.forEach { row -> WorkspaceRowItem(row, inSheet = true) { onOpen(row.workspace) } }
        if (state.archived.isNotEmpty()) {
            ArchivedHead(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
            state.archived.forEach { row -> WorkspaceRowItem(row, inSheet = true) { onOpen(row.workspace) } }
        }
    }
}
