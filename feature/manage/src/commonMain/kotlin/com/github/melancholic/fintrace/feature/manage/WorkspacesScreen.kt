package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.CreationState
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceCreation
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.StatusStrip
import com.github.melancholic.fintrace.core.ui.StatusTarget
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.import_notice_checking
import com.github.melancholic.fintrace.feature.manage.resources.import_notice_done
import com.github.melancholic.fintrace.feature.manage.resources.import_notice_unfinished
import com.github.melancholic.fintrace.feature.manage.resources.list_failed_text
import com.github.melancholic.fintrace.feature.manage.resources.list_failed_title
import com.github.melancholic.fintrace.feature.manage.resources.list_offline_text
import com.github.melancholic.fintrace.feature.manage.resources.list_offline_title
import com.github.melancholic.fintrace.feature.manage.resources.list_retry
import com.github.melancholic.fintrace.feature.manage.resources.list_sign_in
import com.github.melancholic.fintrace.feature.manage.resources.list_sign_in_text
import com.github.melancholic.fintrace.feature.manage.resources.list_sign_in_title
import com.github.melancholic.fintrace.feature.manage.resources.listing_text
import com.github.melancholic.fintrace.feature.manage.resources.listing_title
import com.github.melancholic.fintrace.feature.manage.resources.new_title
import com.github.melancholic.fintrace.feature.manage.resources.new_unfinished
import com.github.melancholic.fintrace.feature.manage.resources.none_check
import com.github.melancholic.fintrace.feature.manage.resources.none_text
import com.github.melancholic.fintrace.feature.manage.resources.none_title
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_archived
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_menu
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_refused
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_settings
import com.github.melancholic.fintrace.feature.manage.resources.workspaces_title
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel

// What the list page leads to; a tap on a workspace opens it, which the app follows by itself.
class WorkspacesActions(
    val settings: () -> Unit,
    val refused: () -> Unit,
    val status: (StatusTarget) -> Unit,
    val add: () -> Unit = {},
    val importing: (WorkspaceId) -> Unit = {},
)

@Composable
fun WorkspacesScreen(actions: WorkspacesActions) {
    val model = koinViewModel<WorkspacesViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val sync by model.syncState.collectAsStateWithLifecycle()
    val progress by koinInject<SyncProgress>().shown.collectAsStateWithLifecycle()
    val notice = notice()
    val seen = seenImport()
    val open: (Workspace) -> Unit = {
        seen(it.id)
        model.open(it)
    }
    WorkspacesContent(state, sync, progress, actions, open, model::retry, notice)
}

@Composable
fun WorkspacesContent(
    state: WorkspacesState,
    sync: SyncState,
    progress: SyncState.Progress?,
    actions: WorkspacesActions,
    onOpen: (Workspace) -> Unit,
    onRetry: () -> Unit,
    notice: Notice? = null,
) {
    PageScaffold(
        stringResource(Res.string.workspaces_title),
        actions = {
            if (state is WorkspacesState.Listed || state == WorkspacesState.None) AddWorkspace(actions.add)
            Menu(sync.refused, actions)
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            StatusStrip(sync, actions.status, progress = progress)
            if (notice != null) NoticeLine(notice) { notice.workspace?.let(actions.importing) ?: actions.add() }
            when (state) {
                WorkspacesState.Loading -> Unit

                is WorkspacesState.Unlisted ->
                    Unlisted(state.stage, onRetry, onSignIn = { actions.status(StatusTarget.SIGN_IN) })

                WorkspacesState.None -> EmptyState(
                    FintraceIcons.wallet,
                    stringResource(Res.string.none_title),
                    text = stringResource(Res.string.none_text),
                ) {
                    ActionButton(stringResource(Res.string.new_title), actions.add, Modifier.fillMaxWidth())
                    ActionButton(
                        stringResource(Res.string.none_check),
                        onRetry,
                        Modifier.fillMaxWidth(),
                        main = false,
                        enabled = sync.activity == SyncState.Activity.IDLE,
                    )
                }

                is WorkspacesState.Listed -> Cards(state, onOpen)
            }
        }
    }
}

@Composable
internal fun AddWorkspace(onClick: () -> Unit) {
    IconButton(onClick) {
        Icon(painterResource(FintraceIcons.plus), stringResource(Res.string.new_title))
    }
}

enum class NoticeKind { NOT_FINISHED, IMPORT_NOT_FINISHED, IMPORT_DONE, IMPORT_CHECKING }

// [workspace]: whose import page it leads to; null: the wizard.
data class Notice(
    val kind: NoticeKind,
    val workspace: WorkspaceId? = null,
)

// How a send or an import ended after its page was left is told of here, and nowhere else.
@Composable
internal fun notice(): Notice? {
    val creation by koinInject<WorkspaceCreation>().state.collectAsStateWithLifecycle()
    val imported by koinInject<Import>().state.collectAsStateWithLifecycle()
    val origin = koinInject<NewDraftHolder>().importing
    if (creation is CreationState.Failed) return Notice(NoticeKind.NOT_FINISHED)
    return importNotice(imported, origin)
}

internal fun importNotice(state: ImportState, origin: ImportOrigin?): Notice? {
    val failed = if (origin is ImportOrigin.Existing) NoticeKind.IMPORT_NOT_FINISHED else NoticeKind.NOT_FINISHED
    return when (state) {
        ImportState.Idle, is ImportState.Running -> null

        is ImportState.Done -> Notice(NoticeKind.IMPORT_DONE, state.workspace)

        is ImportState.Refused -> {
            val watched = state.refusal.code == "IMPORT_NOT_FINISHED"
            Notice(if (watched) NoticeKind.IMPORT_CHECKING else failed, state.workspace)
        }

        is ImportState.Stopped -> {
            val checking = state.why == ImportState.Interruption.UNKNOWN
            Notice(if (checking) NoticeKind.IMPORT_CHECKING else failed, state.workspace)
        }
    }
}

// Opening the workspace an import filled has seen its end.
@Composable
internal fun seenImport(): (WorkspaceId) -> Unit {
    val imports = koinInject<Import>()
    return { opened ->
        val state = imports.state.value
        if (state is ImportState.Done && state.workspace == opened) imports.dismiss()
    }
}

@Composable
internal fun NoticeLine(notice: Notice, onClick: () -> Unit) {
    val text = when (notice.kind) {
        NoticeKind.NOT_FINISHED -> Res.string.new_unfinished
        NoticeKind.IMPORT_NOT_FINISHED -> Res.string.import_notice_unfinished
        NoticeKind.IMPORT_DONE -> Res.string.import_notice_done
        NoticeKind.IMPORT_CHECKING -> Res.string.import_notice_checking
    }
    val failed = notice.kind == NoticeKind.NOT_FINISHED || notice.kind == NoticeKind.IMPORT_NOT_FINISHED
    Text(
        stringResource(text),
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 48.dp)
            .wrapContentHeight().padding(horizontal = 16.dp, vertical = 8.dp),
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Unlisted(
    stage: ListStage,
    onRetry: () -> Unit,
    onSignIn: () -> Unit
) {
    @Composable
    fun stopped(
        title: StringResource,
        text: StringResource,
        action: StringResource = Res.string.list_retry,
        onAction: () -> Unit = onRetry,
    ) = EmptyState(
        FintraceIcons.cloudOff,
        stringResource(title),
        text = stringResource(text),
    ) {
        ActionButton(stringResource(action), onAction, Modifier.fillMaxWidth())
    }

    when (stage) {
        ListStage.FETCHING -> LoadingState(stringResource(Res.string.listing_title), text = stringResource(Res.string.listing_text))

        ListStage.OFFLINE -> stopped(Res.string.list_offline_title, Res.string.list_offline_text)

        ListStage.SIGN_IN_NEEDED ->
            stopped(Res.string.list_sign_in_title, Res.string.list_sign_in_text, Res.string.list_sign_in, onSignIn)

        ListStage.FAILED -> stopped(Res.string.list_failed_title, Res.string.list_failed_text)
    }
}

@Composable
private fun Cards(state: WorkspacesState.Listed, onOpen: (Workspace) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        if (state.live.isNotEmpty()) item { Card(state.live, onOpen) }
        if (state.archived.isNotEmpty()) {
            item { ArchivedHead(Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp)) }
            item { Card(state.archived, onOpen) }
        }
    }
}

@Composable
internal fun ArchivedHead(modifier: Modifier) {
    Text(
        stringResource(Res.string.workspaces_archived),
        modifier.semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Card(rows: List<WorkspaceRow>, onOpen: (Workspace) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column {
            rows.forEachIndexed { index, row ->
                if (index > 0) HorizontalDivider()
                WorkspaceRowItem(row, inSheet = false) { onOpen(row.workspace) }
            }
        }
    }
}

// The bars' menu is out of reach while no workspace is open, and signing out is behind this one.
@Composable
private fun Menu(refused: Int, actions: WorkspacesActions) {
    var open by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Item(
        text: StringResource,
        onClick: () -> Unit,
        count: Int = 0,
    ) = DropdownMenuItem(
        text = { Text(stringResource(text)) },
        onClick = {
            open = false
            onClick()
        },
        trailingIcon = if (count > 0) ({ Badge { Text(count.toString()) } }) else null,
    )

    Box {
        Row(
            Modifier.clip(CircleShape)
                .clickable(role = Role.Button) { open = true }
                .defaultMinSize(48.dp, 48.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (refused > 0) Badge { Text(refused.toString()) }
            Icon(painterResource(FintraceIcons.ellipsisVertical), stringResource(Res.string.workspaces_menu))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
            if (refused > 0) Item(Res.string.workspaces_refused, actions.refused, refused)
            Item(Res.string.workspaces_settings, actions.settings)
        }
    }
}
