package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.form_archive
import com.github.melancholic.fintrace.core.ui.resources.form_not_saved
import com.github.melancholic.fintrace.core.ui.resources.icon_choose
import com.github.melancholic.fintrace.core.ui.resources.name_characters
import com.github.melancholic.fintrace.core.ui.resources.name_label
import com.github.melancholic.fintrace.core.ui.resources.name_required
import com.github.melancholic.fintrace.core.ui.resources.name_too_long
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun FormTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

// Not EmptyState: inside a scrolling form there is no height to fill.
@Composable
fun FormMessage(text: String) {
    Text(
        text,
        Modifier.fillMaxWidth().padding(vertical = 24.dp, horizontal = 8.dp),
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
fun FormNote(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodySmall,
    )
}

// One of a list to pick from, the picked one ticked.
@Composable
fun ChoiceRow(
    chosen: Boolean,
    onClick: () -> Unit,
    indent: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Surface(onClick, Modifier.fillMaxWidth().semantics { selected = chosen }) {
        Row(
            Modifier.heightIn(min = 52.dp).padding(start = 20.dp + indent, end = 20.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
            Box(Modifier.size(20.dp)) {
                if (chosen) {
                    Icon(painterResource(FintraceIcons.check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

// The picture, which opens the icons, beside the name as it is typed.
@Composable
fun NameCard(
    id: String,
    name: String,
    icon: String?,
    onName: (String) -> Unit,
    onIcon: () -> Unit,
    problem: NameProblem?,
    autoFocus: Boolean = false,
    error: String? = null, // one the name's own rules do not know of
) {
    val field = rememberTextFieldState(name)
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect(onName) }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { focus.requestFocus() }
    val label = stringResource(Res.string.name_label)
    val choose = stringResource(Res.string.icon_choose)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box {
                    Surface(
                        onIcon,
                        Modifier.semantics {
                            role = Role.Button
                            contentDescription = choose
                        },
                        shape = MaterialTheme.shapes.small,
                        color = Color.Transparent,
                    ) {
                        EntityIcon(id, name.trim(), icon, size = 56.dp)
                    }
                    // Outside the surface, which would clip it at its rounded corner.
                    Box(
                        Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp)
                            .background(MaterialTheme.colorScheme.surface, CircleShape).padding(2.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape).padding(5.dp),
                    ) {
                        Icon(
                            painterResource(FintraceIcons.pencil),
                            contentDescription = null,
                            Modifier.size(12.dp),
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(label, Modifier.clearAndSetSemantics {}, color = soft, style = MaterialTheme.typography.bodySmall)
                    BasicTextField(
                        field,
                        Modifier.fillMaxWidth().heightIn(min = 32.dp).focusRequester(focus)
                            .semantics { contentDescription = label },
                        textStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        // A name is one line, shown on several where it is long.
                        inputTransformation = InputTransformation {
                            if (asCharSequence().contains('\n')) revertAllChanges()
                        },
                        decorator = { inner ->
                            Box {
                                if (field.text.isEmpty()) {
                                    Text(label, Modifier.clearAndSetSemantics {}, color = soft, style = MaterialTheme.typography.titleLarge)
                                }
                                inner()
                            }
                        },
                    )
                }
            }
        }
        val said = problem?.let { nameProblemText(it) } ?: error
        if (said != null) {
            NameError(said)
        }
    }
}

@Composable
fun nameProblemText(problem: NameProblem): String = stringResource(
    when (problem) {
        NameProblem.REQUIRED -> Res.string.name_required
        NameProblem.TOO_LONG -> Res.string.name_too_long
        NameProblem.CHARACTERS -> Res.string.name_characters
    },
)

// Said under a name that cannot be used.
@Composable
fun NameError(text: String) {
    Text(
        text,
        Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

// One field of a form: what it is, what it says, and the way to change it, if it can be.
@Composable
fun OptionRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null
) {
    val content: @Composable () -> Unit = {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (onClick != null) Icon(painterResource(FintraceIcons.chevronRight), contentDescription = null, Modifier.size(18.dp))
        }
    }
    val shape = MaterialTheme.shapes.extraLarge
    if (onClick == null) {
        Surface(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, shape = shape, content = content)
    } else {
        Surface(onClick, Modifier.fillMaxWidth().semantics { role = Role.Button }, shape = shape, content = content)
    }
}

// The footer of a managing form: its failure, then Archive where there is something to archive, and the main action.
@Composable
fun ManageFooter(
    main: String,
    onMain: () -> Unit,
    failed: Boolean,
    onArchive: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    if (failed) {
        Text(
            stringResource(Res.string.form_not_saved),
            Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (onArchive != null) {
            Button(
                onArchive,
                Modifier.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.error),
            ) {
                Icon(painterResource(FintraceIcons.archive), contentDescription = null, Modifier.padding(end = 6.dp).size(18.dp))
                Text(stringResource(Res.string.form_archive))
            }
        }
        ActionButton(main, onMain, Modifier.weight(1f), enabled = enabled)
    }
}

@Composable
fun SearchField(
    state: TextFieldState,
    hint: String,
    label: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceVariant,
) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(FintraceIcons.search), contentDescription = null, Modifier.size(18.dp), tint = soft)
            BasicTextField(
                state,
                Modifier.weight(1f).semantics { contentDescription = label },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = TextFieldLineLimits.SingleLine,
                decorator = { inner ->
                    if (state.text.isEmpty()) Text(hint, Modifier.clearAndSetSemantics {}, color = soft)
                    inner()
                },
            )
        }
    }
}
