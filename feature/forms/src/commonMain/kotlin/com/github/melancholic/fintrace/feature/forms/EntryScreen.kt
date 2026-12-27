package com.github.melancholic.fintrace.feature.forms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.AmountField
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.ConfirmDialog
import com.github.melancholic.fintrace.core.ui.DateSheet
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.Pill
import com.github.melancholic.fintrace.core.ui.RefusalNote
import com.github.melancholic.fintrace.core.ui.dayHeading
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.core.ui.notRefusedText
import com.github.melancholic.fintrace.core.ui.sendAgainText
import com.github.melancholic.fintrace.core.ui.shortDay
import com.github.melancholic.fintrace.core.ui.timeOnSendAgainText
import com.github.melancholic.fintrace.feature.forms.resources.Res
import com.github.melancholic.fintrace.feature.forms.resources.entry_account
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_expense
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_income
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_planned_expense
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_planned_income
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_planned_transfer
import com.github.melancholic.fintrace.feature.forms.resources.entry_add_transfer
import com.github.melancholic.fintrace.feature.forms.resources.entry_amount
import com.github.melancholic.fintrace.feature.forms.resources.entry_arrives
import com.github.melancholic.fintrace.feature.forms.resources.entry_cancel_operation
import com.github.melancholic.fintrace.feature.forms.resources.entry_cancel_transfer
import com.github.melancholic.fintrace.feature.forms.resources.entry_closes_import
import com.github.melancholic.fintrace.feature.forms.resources.entry_comment
import com.github.melancholic.fintrace.feature.forms.resources.entry_date_hint
import com.github.melancholic.fintrace.feature.forms.resources.entry_delete
import com.github.melancholic.fintrace.feature.forms.resources.entry_delete_operation_text
import com.github.melancholic.fintrace.feature.forms.resources.entry_delete_transfer_text
import com.github.melancholic.fintrace.feature.forms.resources.entry_expense
import com.github.melancholic.fintrace.feature.forms.resources.entry_from
import com.github.melancholic.fintrace.feature.forms.resources.entry_gone
import com.github.melancholic.fintrace.feature.forms.resources.entry_income
import com.github.melancholic.fintrace.feature.forms.resources.entry_leaves
import com.github.melancholic.fintrace.feature.forms.resources.entry_loading
import com.github.melancholic.fintrace.feature.forms.resources.entry_no_account
import com.github.melancholic.fintrace.feature.forms.resources.entry_not_saved
import com.github.melancholic.fintrace.feature.forms.resources.entry_now
import com.github.melancholic.fintrace.feature.forms.resources.entry_planned_balance
import com.github.melancholic.fintrace.feature.forms.resources.entry_planned_balances
import com.github.melancholic.fintrace.feature.forms.resources.entry_planned_for
import com.github.melancholic.fintrace.feature.forms.resources.entry_read_only_account
import com.github.melancholic.fintrace.feature.forms.resources.entry_read_only_workspace
import com.github.melancholic.fintrace.feature.forms.resources.entry_repeat
import com.github.melancholic.fintrace.feature.forms.resources.entry_save
import com.github.melancholic.fintrace.feature.forms.resources.entry_swap
import com.github.melancholic.fintrace.feature.forms.resources.entry_time_on_add
import com.github.melancholic.fintrace.feature.forms.resources.entry_time_on_save
import com.github.melancholic.fintrace.feature.forms.resources.entry_to
import com.github.melancholic.fintrace.feature.forms.resources.entry_transfer
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

// Core's column.
private const val COMMENT_LENGTH = 255

// What can be done on the form.
class EntryActions(
    val close: () -> Unit,
    val type: (EntryType) -> Unit,
    val amount: (String) -> Unit,
    val arrival: (String) -> Unit,
    val account: (AccountId) -> Unit,
    val target: (AccountId) -> Unit,
    val swap: () -> Unit,
    val category: (CategoryId) -> Unit,
    val comment: (String) -> Unit,
    val now: () -> Unit,
    val day: (LocalDate) -> Unit,
    val time: (LocalTime) -> Unit,
    val save: () -> Unit,
    val delete: () -> Unit,
    val repeat: () -> Unit,
    val clockTime: () -> LocalTime, // where the time step starts from "Now"
    val checkToday: () -> Unit = {},
)

@Composable
fun EntryScreen(request: EntryRequest, onClose: () -> Unit) {
    val model = koinViewModel<EntryViewModel> { parametersOf(request) }
    val state by model.state.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val close = {
        focus.clearFocus()
        onClose()
    }
    LaunchedEffect(done) { if (done) close() }
    LifecycleResumeEffect(model) {
        model.checkToday()
        onPauseOrDispose {}
    }
    EntryContent(
        state,
        EntryActions(
            close = close,
            type = model::type,
            amount = model::amount,
            arrival = model::arrival,
            account = model::account,
            target = model::target,
            swap = model::swap,
            category = model::category,
            comment = model::comment,
            now = model::now,
            day = model::day,
            time = model::time,
            save = model::save,
            delete = model::delete,
            repeat = model::repeat,
            clockTime = model::clockTime,
            checkToday = model::checkToday,
        ),
    )
}

@Composable
fun EntryContent(state: EntryState, actions: EntryActions) {
    if (state is EntryState.Form) {
        EntryForm(state, actions)
        return
    }
    FormScaffold(actions.close, header = {}) {
        when (state) {
            EntryState.Loading -> FormMessage(stringResource(Res.string.entry_loading))
            EntryState.Gone -> FormMessage(stringResource(Res.string.entry_gone))
            EntryState.Settled -> FormMessage(notRefusedText())
            EntryState.Closed.Workspace -> FormMessage(stringResource(Res.string.entry_read_only_workspace))
            is EntryState.Closed.ArchivedAccount -> FormMessage(stringResource(Res.string.entry_read_only_account, state.name))
            EntryState.Closed.NoAccount -> FormMessage(stringResource(Res.string.entry_no_account))
            is EntryState.Form -> Unit
        }
    }
}

@Composable
internal fun Failure() {
    Text(
        stringResource(Res.string.entry_not_saved),
        Modifier.fillMaxWidth().padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodySmall,
    )
}

private enum class Sheet { ACCOUNT, TARGET, CATEGORY, DATE }

@Composable
private fun EntryForm(state: EntryState.Form, actions: EntryActions) {
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun open(picker: Sheet) {
        focus.clearFocus()
        if (picker == Sheet.DATE) actions.checkToday()
        sheet = picker
    }
    FormScaffold(
        actions.close,
        header = { Types(state, actions.type) },
        footer = {
            if (state.failed) Failure()
            Footer(state, actions, onDelete = {
                focus.clearFocus()
                deleting = true
            })
        },
    ) {
        state.reason?.let { RefusalNote(it) }
        key(state.refills) { Amounts(state, actions) }
        if (state.type == EntryType.TRANSFER) {
            Sides(state, onFrom = { open(Sheet.ACCOUNT) }, onTo = { open(Sheet.TARGET) }, onSwap = actions.swap)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.type != EntryType.TRANSFER) {
                Pill(state.account?.name ?: stringResource(Res.string.entry_account), { open(Sheet.ACCOUNT) })
            }
            Pill(
                dateText(state),
                { open(Sheet.DATE) },
                icon = FintraceIcons.calendarClock.takeIf { state.planned },
            )
        }
        PlannedNote(state)
        if (state.type != EntryType.TRANSFER) {
            Categories(state.tiles, state.category?.id, onChoose = actions.category, onAll = { open(Sheet.CATEGORY) })
        }
        Comment(state.comment, actions.comment)
        if (state.closesImport) {
            Text(
                stringResource(Res.string.entry_closes_import),
                Modifier.padding(horizontal = 4.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    val dismiss = { sheet = null }
    when (sheet) {
        Sheet.ACCOUNT, Sheet.TARGET -> {
            val from = sheet == Sheet.ACCOUNT
            AccountSheet(
                title = stringResource(
                    when {
                        state.type != EntryType.TRANSFER -> Res.string.entry_account
                        from -> Res.string.entry_from
                        else -> Res.string.entry_to
                    },
                ),
                accounts = if (from) state.accounts else state.targets,
                chosen = if (from) state.account?.id else state.target?.id,
                onChoose = {
                    if (from) actions.account(it) else actions.target(it)
                    dismiss()
                },
                onDismiss = dismiss,
            )
        }

        Sheet.CATEGORY -> state.type.kind?.let { kind ->
            CategorySheet(
                state.categories,
                kind,
                state.category?.id,
                onChoose = {
                    actions.category(it)
                    dismiss()
                },
                onDismiss = dismiss,
            )
        }

        Sheet.DATE -> DateSheet(
            day = state.day,
            today = state.today,
            time = state.time ?: actions.clockTime(),
            timeText = state.time?.let { formatTime(LocalDateTime(state.today, it)) }
                ?: when {
                    state.reason != null -> timeOnSendAgainText()
                    state.editing -> stringResource(Res.string.entry_time_on_save)
                    else -> stringResource(Res.string.entry_time_on_add)
                },
            hint = stringResource(Res.string.entry_date_hint),
            onNow = {
                actions.now()
                dismiss()
            },
            onDay = {
                actions.day(it)
                dismiss()
            },
            onTime = {
                actions.time(it)
                dismiss()
            },
            onDismiss = dismiss,
        )

        null -> Unit
    }
    if (deleting) {
        val transfer = state.type == EntryType.TRANSFER
        ConfirmDialog(
            title = stringResource(if (transfer) Res.string.entry_cancel_transfer else Res.string.entry_cancel_operation),
            text = stringResource(
                if (transfer) Res.string.entry_delete_transfer_text else Res.string.entry_delete_operation_text,
            ),
            confirm = stringResource(Res.string.entry_delete),
            onConfirm = {
                deleting = false
                actions.delete()
            },
            onDismiss = { deleting = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Types(state: EntryState.Form, onType: (EntryType) -> Unit) {
    val colors = SegmentedButtonDefaults.colors(
        activeContainerColor = MaterialTheme.colorScheme.primary,
        activeContentColor = MaterialTheme.colorScheme.onPrimary,
    )
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        state.types.forEachIndexed { index, type ->
            SegmentedButton(
                selected = type == state.type,
                onClick = { onType(type) },
                shape = SegmentedButtonDefaults.itemShape(index, state.types.size),
                colors = colors,
                modifier = Modifier.fillMaxHeight(),
                icon = {},
                label = {
                    val style = MaterialTheme.typography.labelLarge
                    Text(
                        stringResource(
                            when (type) {
                                EntryType.EXPENSE -> Res.string.entry_expense
                                EntryType.INCOME -> Res.string.entry_income
                                EntryType.TRANSFER -> Res.string.entry_transfer
                            },
                        ),
                        // Smaller where three do not fit: a cut word names nothing.
                        autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize, stepSize = 0.5.sp),
                        maxLines = 1,
                        softWrap = false,
                        style = style,
                    )
                },
            )
        }
    }
}

@Composable
private fun Amounts(state: EntryState.Form, actions: EntryActions) {
    val account = state.account
    val target = state.target
    val two = state.twoAmounts && account != null && target != null
    AmountField(
        state.amount,
        actions.amount,
        currency = account?.currency ?: state.currency.orEmpty(),
        label = if (two) stringResource(Res.string.entry_leaves, account.name) else stringResource(Res.string.entry_amount),
        sign = when (state.type) {
            EntryType.EXPENSE -> "−"
            EntryType.INCOME -> "+"
            EntryType.TRANSFER -> ""
        },
        caption = if (two) stringResource(Res.string.entry_leaves, account.name) else null,
        // A new entry starts at its figure.
        autoFocus = !state.editing && state.reason == null && state.amount.isEmpty(),
    )
    if (two) {
        val arrives = stringResource(Res.string.entry_arrives, target.name)
        AmountField(state.arrival, actions.arrival, currency = target.currency, label = arrives, caption = arrives)
    }
}

@Composable
private fun Sides(
    state: EntryState.Form,
    onFrom: () -> Unit,
    onTo: () -> Unit,
    onSwap: () -> Unit
) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Row(Modifier.padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Side(stringResource(Res.string.entry_from), state.account, onFrom)
                Side(stringResource(Res.string.entry_to), state.target, onTo)
            }
            IconButton(onSwap) {
                Icon(painterResource(FintraceIcons.arrowUpDown), stringResource(Res.string.entry_swap))
            }
        }
    }
}

@Composable
private fun Side(
    label: String,
    account: Account?,
    onClick: () -> Unit
) {
    Surface(onClick, Modifier.fillMaxWidth()) {
        FigureRow(
            icon = {
                if (account == null) {
                    EntityIcon(label, "?", null)
                } else {
                    EntityIcon(account.id.value, account.name, account.icon)
                }
            },
            text = {
                Column {
                    Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    Text(
                        account?.name ?: stringResource(Res.string.entry_account),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            },
            figure = {
                account?.let {
                    BalanceText(it.balance, it.currency, style = MaterialTheme.typography.bodyMedium, alignment = Alignment.End)
                }
            },
            modifier = Modifier.heightIn(min = 56.dp).padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun dateText(state: EntryState.Form): String {
    val day = state.day ?: return stringResource(Res.string.entry_now)
    val time = state.time ?: return shortDay(day, state.today)
    return "${shortDay(day, state.today)}, ${formatTime(LocalDateTime(day, time))}"
}

@Composable
private fun PlannedNote(state: EntryState.Form) {
    val day = state.day?.takeIf { state.planned } ?: return
    Surface(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(painterResource(FintraceIcons.calendarClock), contentDescription = null, Modifier.size(20.dp))
            Column {
                Text(
                    stringResource(Res.string.entry_planned_for, dayHeading(day, state.today)),
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    stringResource(
                        if (state.type == EntryType.TRANSFER) {
                            Res.string.entry_planned_balances
                        } else {
                            Res.string.entry_planned_balance
                        },
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
internal fun Comment(
    comment: String,
    onComment: (String) -> Unit,
    color: Color = MaterialTheme.colorScheme.surface,
) {
    val field = rememberTextFieldState(comment)
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect(onComment) }
    val label = stringResource(Res.string.entry_comment)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = color) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(FintraceIcons.pencil), contentDescription = null, Modifier.size(16.dp), tint = soft)
            BasicTextField(
                field,
                Modifier.weight(1f).semantics { contentDescription = label },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                inputTransformation = InputTransformation.maxLength(COMMENT_LENGTH),
                decorator = { inner ->
                    if (field.text.isEmpty()) Text(label, color = soft)
                    inner()
                },
            )
        }
    }
}

@Composable
private fun Footer(
    state: EntryState.Form,
    actions: EntryActions,
    onDelete: () -> Unit
) {
    if (!state.editing) {
        ActionButton(
            if (state.reason != null) sendAgainText() else stringResource(addLabel(state)),
            actions.save,
            Modifier.fillMaxWidth(),
            enabled = state.ready,
        )
        return
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Secondary(stringResource(Res.string.entry_delete), FintraceIcons.trash, onDelete, error = true)
        Secondary(stringResource(Res.string.entry_repeat), FintraceIcons.repeat, actions.repeat)
        ActionButton(stringResource(Res.string.entry_save), actions.save, Modifier.weight(1f), enabled = state.ready)
    }
}

@Composable
private fun Secondary(
    text: String,
    icon: DrawableResource,
    onClick: () -> Unit,
    error: Boolean = false,
) {
    Button(
        onClick,
        Modifier.heightIn(min = 48.dp),
        shape = MaterialTheme.shapes.medium,
        colors = ButtonDefaults.buttonColors(
            MaterialTheme.colorScheme.surface,
            if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.padding(end = 6.dp).size(18.dp))
        Text(text)
    }
}

private fun addLabel(state: EntryState.Form) = when (state.type) {
    EntryType.EXPENSE -> if (state.planned) Res.string.entry_add_planned_expense else Res.string.entry_add_expense
    EntryType.INCOME -> if (state.planned) Res.string.entry_add_planned_income else Res.string.entry_add_income
    EntryType.TRANSFER -> if (state.planned) Res.string.entry_add_planned_transfer else Res.string.entry_add_transfer
}
