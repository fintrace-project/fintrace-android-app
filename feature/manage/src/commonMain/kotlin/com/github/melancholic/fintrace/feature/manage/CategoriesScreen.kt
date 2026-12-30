package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.englishPluralStringResource
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.categories_add
import com.github.melancholic.fintrace.feature.manage.resources.categories_archived
import com.github.melancholic.fintrace.feature.manage.resources.categories_closed
import com.github.melancholic.fintrace.feature.manage.resources.categories_expense
import com.github.melancholic.fintrace.feature.manage.resources.categories_income
import com.github.melancholic.fintrace.feature.manage.resources.categories_inside
import com.github.melancholic.fintrace.feature.manage.resources.categories_loading
import com.github.melancholic.fintrace.feature.manage.resources.categories_not_saved
import com.github.melancholic.fintrace.feature.manage.resources.categories_open
import com.github.melancholic.fintrace.feature.manage.resources.categories_others_note
import com.github.melancholic.fintrace.feature.manage.resources.categories_restore
import com.github.melancholic.fintrace.feature.manage.resources.categories_restore_note
import com.github.melancholic.fintrace.feature.manage.resources.categories_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

// What the list of categories leads to.
class CategoriesActions(
    val back: () -> Unit,
    val add: (parent: CategoryId) -> Unit,
    val open: (CategoryId) -> Unit,
)

@Composable
fun CategoriesScreen(actions: CategoriesActions) {
    val model = koinViewModel<CategoriesViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    CategoriesContent(
        state,
        actions,
        onKind = model::kind,
        onArchived = model::toggleArchived,
        onRestore = model::restore,
        onRetry = model::retry,
    )
}

@Composable
fun CategoriesContent(
    state: CategoriesState,
    actions: CategoriesActions,
    onKind: (Kind) -> Unit,
    onArchived: () -> Unit,
    onRestore: (CategoryId) -> Unit,
    onRetry: () -> Unit,
) {
    val loaded = state as? CategoriesState.Loaded
    PageScaffold(
        stringResource(Res.string.categories_title),
        onBack = actions.back,
        actions = {
            if (loaded?.writable == true) {
                IconButton({ actions.add(loaded.root) }) {
                    Icon(painterResource(FintraceIcons.plus), stringResource(Res.string.categories_add))
                }
            }
        },
    ) { insets ->
        val page = Modifier.padding(insets)
        when (state) {
            CategoriesState.Loading -> LoadingState(stringResource(Res.string.categories_loading), page)
            is CategoriesState.NeverPulled -> FirstPullPage(state.stage, onRetry, page)
            is CategoriesState.Loaded -> Tree(state, actions, insets, onKind, onArchived, onRestore)
        }
    }
}

@Composable
private fun Tree(
    state: CategoriesState.Loaded,
    actions: CategoriesActions,
    insets: PaddingValues,
    onKind: (Kind) -> Unit,
    onArchived: () -> Unit,
    onRestore: (CategoryId) -> Unit,
) {
    val open = actions.open.takeIf { state.writable }
    // One card drawn row by row, so that a long tree scrolls lazily.
    val last = state.rows.size
    LazyColumn(Modifier.fillMaxSize().padding(insets), contentPadding = PaddingValues(16.dp)) {
        item { Kinds(state.kind, onKind) }
        items(state.rows.size, key = { state.rows[it].category.id.value }) { index ->
            val row = state.rows[index]
            Piece(first = index == 0, last = false) {
                if (index > 0 && row.depth == 0) HorizontalDivider()
                CategoryLine(row.category, row.depth, onClick = open?.let { { it(row.category.id) } })
            }
        }
        item(key = state.others.id.value) {
            Piece(first = last == 0, last = true) {
                if (last > 0) HorizontalDivider()
                CategoryLine(state.others, note = stringResource(Res.string.categories_others_note))
            }
        }
        if (state.archivedCount > 0) {
            item { ArchivedLine(state.archivedCount, state.archivedOpen, onArchived) }
            if (state.archivedOpen) {
                items(state.restorable.size, key = { state.restorable[it].category.id.value }) { index ->
                    val row = state.restorable[index]
                    Piece(first = index == 0, last = index == state.restorable.lastIndex) {
                        if (index > 0) HorizontalDivider()
                        CategoryLine(
                            row.category,
                            note = row.inside.takeIf { it > 0 }
                                ?.let { englishPluralStringResource(Res.plurals.categories_inside, it, it) },
                            trailing = if (state.writable) {
                                { Restore { onRestore(row.category.id) } }
                            } else {
                                null
                            },
                        )
                    }
                }
                item {
                    Column(Modifier.padding(top = 8.dp)) { FormNote(stringResource(Res.string.categories_restore_note)) }
                }
            }
        }
        if (state.failed) {
            item {
                Text(
                    stringResource(Res.string.categories_not_saved),
                    Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun Piece(
    first: Boolean,
    last: Boolean,
    content: @Composable () -> Unit
) {
    val round = MaterialTheme.shapes.extraLarge
    val square = CornerSize(0.dp)
    val shape = round.copy(
        topStart = if (first) round.topStart else square,
        topEnd = if (first) round.topEnd else square,
        bottomStart = if (last) round.bottomStart else square,
        bottomEnd = if (last) round.bottomEnd else square,
    )
    Surface(Modifier.fillMaxWidth(), shape = shape) { Column { content() } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Kinds(chosen: Kind, onKind: (Kind) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(bottom = 10.dp).height(IntrinsicSize.Min)) {
        listOf(Kind.EXPENSE, Kind.INCOME).forEachIndexed { index, kind ->
            SegmentedButton(
                selected = kind == chosen,
                onClick = { onKind(kind) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                modifier = Modifier.fillMaxHeight(),
                icon = {},
                label = {
                    Text(
                        stringResource(if (kind == Kind.EXPENSE) Res.string.categories_expense else Res.string.categories_income),
                    )
                },
            )
        }
    }
}

// Deeper levels stop moving right, so that a name keeps its room.
@Composable
private fun indent(depth: Int): Dp {
    val step = if (LocalDensity.current.fontScale > 1.3f) 12.dp else 36.dp
    return step * minOf(depth, 4)
}

@Composable
internal fun CategoryLine(
    category: Category,
    depth: Int = 0,
    note: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val clickable = if (onClick == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onClick)
    // At large text a button beside the name leaves it no room.
    val below = trailing != null && LocalDensity.current.fontScale > 1.3f
    Column(
        clickable.fillMaxWidth()
            .heightIn(min = if (depth == 0) 56.dp else 48.dp)
            .padding(start = 16.dp + indent(depth), end = 16.dp, top = 6.dp, bottom = 6.dp)
            .semantics(mergeDescendants = trailing == null) {},
        verticalArrangement = Arrangement.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            EntityIcon(category.id.value, category.name, category.icon, size = if (depth == 0) 40.dp else 32.dp)
            Column(Modifier.weight(1f)) {
                Text(category.name, style = MaterialTheme.typography.labelLarge)
                note?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (trailing != null) {
                if (!below) trailing()
            } else if (onClick != null) {
                Icon(painterResource(FintraceIcons.chevronRight), contentDescription = null, Modifier.size(18.dp))
            }
        }
        if (below) Box(Modifier.align(Alignment.End)) { trailing() }
    }
}

@Composable
private fun Restore(onClick: () -> Unit) {
    Button(
        onClick,
        Modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.primary,
        ),
    ) {
        Text(stringResource(Res.string.categories_restore))
    }
}

@Composable
private fun ArchivedLine(
    count: Int,
    open: Boolean,
    onClick: () -> Unit
) {
    val state = stringResource(if (open) Res.string.categories_open else Res.string.categories_closed)
    Surface(
        onClick,
        Modifier.fillMaxWidth().padding(vertical = 10.dp).semantics { stateDescription = state },
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val soft = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(painterResource(FintraceIcons.archive), contentDescription = null, Modifier.size(18.dp), tint = soft)
            Text(
                englishPluralStringResource(Res.plurals.categories_archived, count, count),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
            )
            Icon(
                painterResource(FintraceIcons.chevronDown),
                contentDescription = null,
                Modifier.size(18.dp).rotate(if (open) 180f else 0f),
                tint = soft,
            )
        }
    }
}
