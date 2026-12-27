package com.github.melancholic.fintrace.composeapp

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.composeapp.resources.Res
import com.github.melancholic.fintrace.composeapp.resources.bar_add
import com.github.melancholic.fintrace.composeapp.resources.bar_menu
import com.github.melancholic.fintrace.composeapp.resources.page_categories
import com.github.melancholic.fintrace.composeapp.resources.page_refused
import com.github.melancholic.fintrace.composeapp.resources.page_settings
import com.github.melancholic.fintrace.composeapp.resources.strip_archived
import com.github.melancholic.fintrace.core.domain.SyncState
import com.github.melancholic.fintrace.core.domain.Workspace
import com.github.melancholic.fintrace.core.domain.WorkspaceStatus
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.StatusStrip
import com.github.melancholic.fintrace.core.ui.StatusTarget
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// Five places share the width of a phone: larger labels would be cut.
private const val LARGEST_LABEL_SCALE = 1.2f

@Composable
internal fun WorkspaceBar(
    workspace: Workspace?,
    sync: SyncState,
    progress: SyncState.Progress?,
    // False while pages are changing: a second tap on a closing form's Close or Back lands on this bar.
    settled: () -> Boolean,
    onWorkspaces: () -> Unit,
    onCategories: () -> Unit,
    onRefused: () -> Unit,
    onSettings: () -> Unit,
    onStatus: (StatusTarget) -> Unit,
) {
    val insets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    Column(Modifier.background(MaterialTheme.colorScheme.background).windowInsetsPadding(insets)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) { Pill(workspace?.name.orEmpty()) { if (settled()) onWorkspaces() } }
            Menu(sync.refused, settled, onCategories, onRefused, onSettings)
        }
        if (workspace?.status == WorkspaceStatus.ARCHIVED) ArchivedStrip()
        StatusStrip(sync, onStatus, progress = progress)
    }
}

@Composable
private fun ArchivedStrip() {
    Text(
        stringResource(Res.string.strip_archived),
        Modifier.fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .heightIn(min = 32.dp)
            .wrapContentHeight()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

@Composable
private fun Pill(name: String, onClick: () -> Unit) {
    Surface(onClick, shape = CircleShape) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name,
                Modifier.weight(1f, fill = false).padding(end = 6.dp),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                painterResource(FintraceIcons.chevronDown),
                contentDescription = null,
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Menu(
    refused: Int,
    settled: () -> Boolean,
    onCategories: () -> Unit,
    onRefused: () -> Unit,
    onSettings: () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun Item(
        text: String,
        onClick: () -> Unit,
        count: Int = 0
    ) = DropdownMenuItem(
        text = { Text(text) },
        onClick = {
            open = false
            onClick()
        },
        trailingIcon = if (count > 0) ({ Badge { Text(count.toString()) } }) else null,
    )

    Box {
        Row(
            Modifier.clip(CircleShape)
                .clickable(role = Role.Button) { if (settled()) open = true }
                .defaultMinSize(48.dp, 48.dp)
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Beside the icon: over it, a count would hide the dots.
            if (refused > 0) Badge { Text(refused.toString()) }
            Icon(painterResource(FintraceIcons.ellipsisVertical), stringResource(Res.string.bar_menu))
        }
        DropdownMenu(open, onDismissRequest = { open = false }, shape = MaterialTheme.shapes.large) {
            Item(stringResource(Res.string.page_categories), onCategories)
            Item(stringResource(Res.string.page_refused), onRefused, refused)
            Item(stringResource(Res.string.page_settings), onSettings)
        }
    }
}

@Composable
internal fun TabBar(
    selected: Tab,
    canAdd: Boolean,
    onTab: (Tab) -> Unit,
    onAdd: () -> Unit,
) {
    val density = LocalDensity.current
    val labels = Density(density.density, density.fontScale.coerceAtMost(LARGEST_LABEL_SCALE))

    @Composable
    fun RowScope.Item(tab: Tab) = NavigationBarItem(
        selected = tab == selected,
        onClick = { onTab(tab) },
        icon = { Icon(painterResource(tab.icon), contentDescription = null, Modifier.size(22.dp)) },
        label = {
            Text(
                stringResource(tab.label),
                fontWeight = if (tab == selected) FontWeight.Bold else FontWeight.Medium,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    )

    CompositionLocalProvider(LocalDensity provides labels) {
        NavigationBar {
            Item(Tab.OVERVIEW)
            Item(Tab.ACCOUNTS)
            if (canAdd) {
                Box(Modifier.weight(1f).align(Alignment.CenterVertically), contentAlignment = Alignment.Center) {
                    Surface(onClick = onAdd, Modifier.size(56.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(painterResource(FintraceIcons.plus), stringResource(Res.string.bar_add))
                        }
                    }
                }
            }
            Item(Tab.OPERATIONS)
            Item(Tab.STATISTICS)
        }
    }
}
