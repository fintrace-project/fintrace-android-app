package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.icon_empty
import com.github.melancholic.fintrace.core.ui.resources.icon_hint
import com.github.melancholic.fintrace.core.ui.resources.icon_none
import com.github.melancholic.fintrace.core.ui.resources.icon_search
import com.github.melancholic.fintrace.core.ui.resources.icon_search_label
import com.github.melancholic.fintrace.core.ui.resources.icon_title
import com.github.melancholic.fintrace.core.ui.resources.icon_use
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// A page over a form: what is picked here reaches the form with its button only.
@Composable
fun IconPicker(
    id: String,
    name: String,
    icon: String?,
    onUse: (String?) -> Unit,
    onClose: () -> Unit,
) {
    var chosen by rememberSaveable { mutableStateOf(icon) }
    var chip by rememberSaveable { mutableStateOf(IconChip.ALL) }
    val search = rememberTextFieldState()
    // The keyboard of the name being typed stays up otherwise, over the icons.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onClose)
    val labels = ICON_CATALOG.associateWith { stringResource(it.label) }
    val chipLabels = IconChip.entries.associateWith { stringResource(it.label) }
    val found = findIcons(search.text.toString(), chip, labels, chipLabels)
    FormScaffold(
        onClose,
        header = { FormTitle(stringResource(Res.string.icon_title)) },
        footer = { ActionButton(stringResource(Res.string.icon_use), { onUse(chosen) }, Modifier.fillMaxWidth()) },
    ) {
        // A tile with nothing on it may be the page's own colour: it gets the form's card under it.
        val bare = name.isBlank() && catalogIcon(chosen) == null
        Surface(
            Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = if (bare) MaterialTheme.colorScheme.surface else Color.Transparent,
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EntityIcon(id, name, chosen, size = 56.dp)
                Text(name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
        }
        SearchField(
            search,
            hint = stringResource(Res.string.icon_search),
            label = stringResource(Res.string.icon_search_label),
            color = MaterialTheme.colorScheme.surface,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconChip.entries.forEach {
                FilterChip(
                    selected = it == chip,
                    onClick = { chip = it },
                    label = { Text(chipLabels.getValue(it)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        val columns = if (LocalDensity.current.fontScale > 1.3f) 5 else 6
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // "No icon" is always offered, whatever is searched.
                (listOf(null) + found).chunked(columns).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach {
                            Cell(
                                it?.picture ?: FintraceIcons.circleOff,
                                it?.let(labels::getValue) ?: stringResource(Res.string.icon_none),
                                chosen = chosen == it?.name,
                                onClick = { chosen = it?.name },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        val soft = MaterialTheme.colorScheme.onSurfaceVariant
        if (found.isEmpty()) Text(stringResource(Res.string.icon_empty), Modifier.padding(horizontal = 4.dp), color = soft)
        Text(
            stringResource(Res.string.icon_hint),
            Modifier.padding(horizontal = 4.dp),
            color = soft,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun Cell(
    picture: DrawableResource,
    label: String,
    chosen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        onClick,
        modifier.semantics {
            role = Role.Button
            selected = chosen
            contentDescription = label
        },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = if (chosen) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Box(Modifier.heightIn(min = 52.dp), contentAlignment = Alignment.Center) {
            Icon(painterResource(picture), contentDescription = null, Modifier.size(22.dp))
        }
    }
}
