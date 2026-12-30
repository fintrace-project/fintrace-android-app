package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.ui.ChoiceRow
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.FormTitle
import com.github.melancholic.fintrace.core.ui.IconPicker
import com.github.melancholic.fintrace.core.ui.ManageFooter
import com.github.melancholic.fintrace.core.ui.NameCard
import com.github.melancholic.fintrace.core.ui.OptionRow
import com.github.melancholic.fintrace.core.ui.RefusalNote
import com.github.melancholic.fintrace.core.ui.SharedButtons
import com.github.melancholic.fintrace.core.ui.englishPluralStringResource
import com.github.melancholic.fintrace.core.ui.notRefusedText
import com.github.melancholic.fintrace.core.ui.sendAgainText
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.categories_loading
import com.github.melancholic.fintrace.feature.manage.resources.category_add
import com.github.melancholic.fintrace.feature.manage.resources.category_add_sub
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_cancel
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_confirm
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_restore
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_text
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_title
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_with
import com.github.melancholic.fintrace.feature.manage.resources.category_archived
import com.github.melancholic.fintrace.feature.manage.resources.category_closes_import
import com.github.melancholic.fintrace.feature.manage.resources.category_edit
import com.github.melancholic.fintrace.feature.manage.resources.category_gone
import com.github.melancholic.fintrace.feature.manage.resources.category_inside
import com.github.melancholic.fintrace.feature.manage.resources.category_inside_none
import com.github.melancholic.fintrace.feature.manage.resources.category_inside_note
import com.github.melancholic.fintrace.feature.manage.resources.category_inside_unusable
import com.github.melancholic.fintrace.feature.manage.resources.category_last_two
import com.github.melancholic.fintrace.feature.manage.resources.category_new
import com.github.melancholic.fintrace.feature.manage.resources.category_read_only
import com.github.melancholic.fintrace.feature.manage.resources.category_save
import com.github.melancholic.fintrace.feature.manage.resources.category_subcategories
import com.github.melancholic.fintrace.feature.manage.resources.category_top_level
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

// What can be done on the form.
class CategoryFormActions(
    val close: () -> Unit,
    val name: (String) -> Unit,
    val icon: (String?) -> Unit,
    val inside: (CategoryId) -> Unit,
    val save: () -> Unit,
    val archive: () -> Unit,
    val open: (CategoryId) -> Unit,
    val addInside: (CategoryId) -> Unit,
)

@Composable
fun CategoryFormScreen(
    request: CategoryRequest,
    onClose: () -> Unit,
    onOpen: (CategoryId) -> Unit,
    onAddInside: (CategoryId) -> Unit,
) {
    val model = koinViewModel<CategoryFormViewModel> { parametersOf(request) }
    val state by model.state.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val close = {
        focus.clearFocus()
        onClose()
    }
    LaunchedEffect(done) { if (done) close() }
    CategoryFormContent(
        state,
        CategoryFormActions(
            close = close,
            name = model::name,
            icon = model::icon,
            inside = model::inside,
            save = model::save,
            archive = model::archive,
            open = {
                focus.clearFocus()
                onOpen(it)
            },
            addInside = {
                focus.clearFocus()
                onAddInside(it)
            },
        ),
    )
}

@Composable
fun CategoryFormContent(state: CategoryFormState, actions: CategoryFormActions) {
    if (state is CategoryFormState.Form) {
        CategoryForm(state, actions)
        return
    }
    FormScaffold(actions.close, header = {}) {
        when (state) {
            CategoryFormState.Loading -> FormMessage(stringResource(Res.string.categories_loading))
            CategoryFormState.Gone -> FormMessage(stringResource(Res.string.category_gone))
            CategoryFormState.Settled -> FormMessage(notRefusedText())
            CategoryFormState.Closed.Workspace -> FormMessage(stringResource(Res.string.category_read_only))
            is CategoryFormState.Closed.Archived -> FormMessage(stringResource(Res.string.category_archived, state.name))
            is CategoryFormState.Form -> Unit
        }
    }
}

private enum class Over { ICON, INSIDE, ARCHIVE }

@Composable
private fun CategoryForm(state: CategoryFormState.Form, actions: CategoryFormActions) {
    var over by rememberSaveable { mutableStateOf<Over?>(null) }
    val focus = LocalFocusManager.current
    fun open(next: Over) {
        focus.clearFocus()
        over = next
    }
    val dismiss = { over = null }
    if (over == Over.ICON) {
        IconPicker(
            state.id,
            state.name.trim(),
            state.icon,
            onUse = {
                actions.icon(it)
                dismiss()
            },
            onClose = dismiss,
        )
        return
    }
    FormScaffold(
        actions.close,
        header = { FormTitle(stringResource(if (state.editing) Res.string.category_edit else Res.string.category_new)) },
        footer = {
            if (state.closesImport) {
                Box(Modifier.padding(bottom = 8.dp)) { FormNote(stringResource(Res.string.category_closes_import)) }
            }
            ManageFooter(
                when {
                    state.reason != null -> sendAgainText()
                    state.editing -> stringResource(Res.string.category_save)
                    else -> stringResource(Res.string.category_add)
                },
                onMain = actions.save,
                failed = state.failed,
                onArchive = if (state.editing && state.reason == null) {
                    { open(Over.ARCHIVE) }
                } else {
                    null
                },
                enabled = !state.parentUnusable,
            )
        },
    ) {
        state.reason?.let { RefusalNote(it) }
        NameCard(
            state.id,
            state.name,
            state.icon,
            onName = actions.name,
            onIcon = { open(Over.ICON) },
            problem = state.problem,
            // A refused name is there to be typed over.
            autoFocus = (!state.editing && state.reason == null && state.name.isEmpty()) ||
                state.reason == RefusalReason.WrongField(RefusalReason.Field.NAME),
        )
        OptionRow(
            stringResource(Res.string.category_inside),
            when {
                state.unchosen -> stringResource(Res.string.category_inside_none)
                state.parent.id == state.top -> stringResource(Res.string.category_top_level)
                else -> state.parent.name
            },
            onClick = { open(Over.INSIDE) },
        )
        if (state.parentUnusable && !state.unchosen) {
            Text(
                stringResource(Res.string.category_inside_unusable, state.parent.name),
                Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (state.editing && state.reason == null) Subcategories(state, actions)
    }
    when (over) {
        Over.INSIDE -> InsideSheet(
            state,
            onChoose = {
                actions.inside(it)
                dismiss()
            },
            onDismiss = dismiss,
        )

        Over.ARCHIVE -> ArchiveSheet(
            state,
            onConfirm = {
                dismiss()
                actions.archive()
            },
            onDismiss = dismiss,
        )

        else -> Unit
    }
}

@Composable
private fun Subcategories(state: CategoryFormState.Form, actions: CategoryFormActions) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column {
            Text(
                stringResource(Res.string.category_subcategories),
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            state.subcategories.forEach {
                HorizontalDivider()
                CategoryLine(it, onClick = { actions.open(it.id) })
            }
            HorizontalDivider()
            Row(
                Modifier.fillMaxWidth()
                    .clickable(role = Role.Button) { actions.addInside(CategoryId(state.id)) }
                    .heightIn(min = 56.dp)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Picture(FintraceIcons.plus, MaterialTheme.colorScheme.secondaryContainer)
                Text(
                    stringResource(Res.string.category_add_sub),
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun Picture(icon: DrawableResource, color: Color,) {
    Box(Modifier.size(40.dp).background(color, MaterialTheme.shapes.small), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
    }
}

// The content scrolls, the buttons stay in view.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(
    onDismiss: () -> Unit,
    buttons: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) { content() }
            buttons?.invoke()
        }
    }
}

@Composable
private fun InsideSheet(
    state: CategoryFormState.Form,
    onChoose: (CategoryId) -> Unit,
    onDismiss: () -> Unit,
) = Sheet(onDismiss) {
    Text(
        stringResource(Res.string.category_inside),
        Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Target(
        stringResource(Res.string.category_top_level),
        picture = { Picture(FintraceIcons.list, MaterialTheme.colorScheme.surfaceVariant) },
        chosen = !state.unchosen && state.parent.id == state.top,
        depth = 0,
        onClick = { onChoose(state.top) },
    )
    state.targets.forEach { (category, depth) ->
        Target(
            category.name,
            picture = { EntityIcon(category.id.value, category.name, category.icon, size = if (depth == 0) 40.dp else 32.dp) },
            chosen = state.parent.id == category.id,
            depth = depth,
            onClick = { onChoose(category.id) },
        )
    }
    if (state.editing) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { FormNote(stringResource(Res.string.category_inside_note)) }
    }
}

@Composable
private fun Target(
    name: String,
    picture: @Composable () -> Unit,
    chosen: Boolean,
    depth: Int,
    onClick: () -> Unit,
) = ChoiceRow(chosen, onClick, indent = 32.dp * minOf(depth, 4)) {
    picture()
    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun ArchiveSheet(
    state: CategoryFormState.Form,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(
    onDismiss,
    buttons = {
        SharedButtons(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) { share ->
            Button(
                onDismiss,
                share(1f),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface),
            ) {
                Text(stringResource(Res.string.category_archive_cancel))
            }
            Button(
                onConfirm,
                share(1f),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
            ) {
                Text(stringResource(Res.string.category_archive_confirm))
            }
        }
    },
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(Res.string.category_archive_title, state.savedName),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        val names = state.descendants.map { it.name }
        if (names.isNotEmpty()) {
            val joined = if (names.size == 1) {
                names.single()
            } else {
                stringResource(Res.string.category_last_two, names.dropLast(1).joinToString(", "), names.last())
            }
            Text(englishPluralStringResource(Res.plurals.category_archive_with, names.size, joined))
        }
        val text = stringResource(Res.string.category_archive_text)
        Text(
            if (names.isEmpty()) text else "$text ${stringResource(Res.string.category_archive_restore, state.savedName)}",
        )
    }
}
