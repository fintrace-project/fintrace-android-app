package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.WorkspaceAvatar
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.workspace_active
import com.github.melancholic.fintrace.feature.manage.resources.workspace_deleted
import com.github.melancholic.fintrace.feature.manage.resources.workspace_importing
import com.github.melancholic.fintrace.feature.manage.resources.workspace_is_archived
import com.github.melancholic.fintrace.feature.manage.resources.workspace_new
import com.github.melancholic.fintrace.feature.manage.resources.workspace_not_on_phone
import com.github.melancholic.fintrace.feature.manage.resources.workspace_syncing
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// The same row on the page and in the sheet, where the open one is ticked in place of the arrows.
@Composable
internal fun WorkspaceRowItem(
    row: WorkspaceRow,
    inSheet: Boolean,
    onOpen: () -> Unit,
) {
    val workspace = row.workspace
    val status = stringResource(
        when {
            workspace.gone -> Res.string.workspace_deleted
            workspace.status == WorkspaceStatus.ACTIVE -> Res.string.workspace_active
            workspace.status == WorkspaceStatus.NEW -> Res.string.workspace_new
            workspace.status == WorkspaceStatus.IMPORTING -> Res.string.workspace_importing
            else -> Res.string.workspace_is_archived
        },
    )
    val note = when (row.note) {
        RowNote.SYNCING -> stringResource(Res.string.workspace_syncing)
        RowNote.NOT_ON_PHONE -> stringResource(Res.string.workspace_not_on_phone)
        null -> null
    }
    val open = inSheet && row.open
    Row(
        Modifier.fillMaxWidth()
            .background(if (open) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onOpen)
            .semantics { if (open) selected = true }
            .heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceAvatar(workspace.id, workspace.name)
        Column(Modifier.weight(1f)) {
            Text(workspace.name, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(workspace.defaultCurrency, status, note).joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        val trailing = Modifier.size(20.dp)
        when {
            row.opening || workspace.status == WorkspaceStatus.IMPORTING -> CircularProgressIndicator(trailing, strokeWidth = 2.dp)
            open -> Icon(painterResource(FintraceIcons.check), contentDescription = null, trailing)
            !inSheet -> Icon(painterResource(FintraceIcons.chevronRight), contentDescription = null, trailing)
        }
    }
}
