package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspacesSheet(
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
    onImport: (WorkspaceId) -> Unit = {},
) {
    val model = koinViewModel<WorkspacesViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val notice = notice()
    val seen = seenImport()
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

            is WorkspacesState.Listed -> WorkspacesSheetContent(
                listed,
                notice,
                onAdd = {
                    onDismiss()
                    onAdd()
                },
                onImport = {
                    onDismiss()
                    onImport(it)
                },
            ) {
                seen(it.id)
                model.open(it, onDismiss)
            }

            // Neither is met while a workspace is open.
            is WorkspacesState.Unlisted, WorkspacesState.None -> Unit
        }
    }
}

@Composable
fun WorkspacesSheetContent(
    state: WorkspacesState.Listed,
    notice: Notice? = null,
    onAdd: () -> Unit = {},
    onImport: (WorkspaceId) -> Unit = {},
    onOpen: (Workspace) -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(Res.string.workspaces_title),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            AddWorkspace(onAdd)
        }
        HorizontalDivider()
        if (notice != null) NoticeLine(notice) { notice.workspace?.let(onImport) ?: onAdd() }
        state.live.forEach { row -> WorkspaceRowItem(row, inSheet = true) { onOpen(row.workspace) } }
        if (state.archived.isNotEmpty()) {
            ArchivedHead(Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp))
            state.archived.forEach { row -> WorkspaceRowItem(row, inSheet = true) { onOpen(row.workspace) } }
        }
    }
}
