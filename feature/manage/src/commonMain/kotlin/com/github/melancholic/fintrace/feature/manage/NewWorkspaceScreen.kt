package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.NameProblem
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.domain.newId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.ConfirmDialog
import com.github.melancholic.fintrace.core.ui.CurrencyRowField
import com.github.melancholic.fintrace.core.ui.CurrencySheet
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.FormTitle
import com.github.melancholic.fintrace.core.ui.IconPicker
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.NameCard
import com.github.melancholic.fintrace.core.ui.NameError
import com.github.melancholic.fintrace.core.ui.OnItField
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.SharedButtons
import com.github.melancholic.fintrace.core.ui.nameProblemText
import com.github.melancholic.fintrace.core.ui.stoppedText
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.category_add
import com.github.melancholic.fintrace.feature.manage.resources.category_add_sub
import com.github.melancholic.fintrace.feature.manage.resources.category_edit
import com.github.melancholic.fintrace.feature.manage.resources.category_new
import com.github.melancholic.fintrace.feature.manage.resources.category_subcategories
import com.github.melancholic.fintrace.feature.manage.resources.new_account_add
import com.github.melancholic.fintrace.feature.manage.resources.new_account_edit
import com.github.melancholic.fintrace.feature.manage.resources.new_account_new
import com.github.melancholic.fintrace.feature.manage.resources.new_accounts_lede
import com.github.melancholic.fintrace.feature.manage.resources.new_accounts_title
import com.github.melancholic.fintrace.feature.manage.resources.new_add_account
import com.github.melancholic.fintrace.feature.manage.resources.new_add_category
import com.github.melancholic.fintrace.feature.manage.resources.new_back
import com.github.melancholic.fintrace.feature.manage.resources.new_close
import com.github.melancholic.fintrace.feature.manage.resources.new_create
import com.github.melancholic.fintrace.feature.manage.resources.new_create_now
import com.github.melancholic.fintrace.feature.manage.resources.new_creating
import com.github.melancholic.fintrace.feature.manage.resources.new_currency_note
import com.github.melancholic.fintrace.feature.manage.resources.new_currency_refused
import com.github.melancholic.fintrace.feature.manage.resources.new_default_name
import com.github.melancholic.fintrace.feature.manage.resources.new_default_name_numbered
import com.github.melancholic.fintrace.feature.manage.resources.new_done
import com.github.melancholic.fintrace.feature.manage.resources.new_duplicate
import com.github.melancholic.fintrace.feature.manage.resources.new_expense_title
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_missing
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_more
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_no_answer
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_no_answer_one
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_refused
import com.github.melancholic.fintrace.feature.manage.resources.new_failed_title
import com.github.melancholic.fintrace.feature.manage.resources.new_how
import com.github.melancholic.fintrace.feature.manage.resources.new_income_title
import com.github.melancholic.fintrace.feature.manage.resources.new_leave
import com.github.melancholic.fintrace.feature.manage.resources.new_leave_text
import com.github.melancholic.fintrace.feature.manage.resources.new_leave_title
import com.github.melancholic.fintrace.feature.manage.resources.new_lede
import com.github.melancholic.fintrace.feature.manage.resources.new_loading
import com.github.melancholic.fintrace.feature.manage.resources.new_name
import com.github.melancholic.fintrace.feature.manage.resources.new_name_refused
import com.github.melancholic.fintrace.feature.manage.resources.new_next
import com.github.melancholic.fintrace.feature.manage.resources.new_no_balance
import com.github.melancholic.fintrace.feature.manage.resources.new_offline
import com.github.melancholic.fintrace.feature.manage.resources.new_open_without
import com.github.melancholic.fintrace.feature.manage.resources.new_opening
import com.github.melancholic.fintrace.feature.manage.resources.new_opening_later
import com.github.melancholic.fintrace.feature.manage.resources.new_progress
import com.github.melancholic.fintrace.feature.manage.resources.new_refused
import com.github.melancholic.fintrace.feature.manage.resources.new_remove
import com.github.melancholic.fintrace.feature.manage.resources.new_remove_named
import com.github.melancholic.fintrace.feature.manage.resources.new_retry
import com.github.melancholic.fintrace.feature.manage.resources.new_skip
import com.github.melancholic.fintrace.feature.manage.resources.new_start_empty
import com.github.melancholic.fintrace.feature.manage.resources.new_start_empty_text
import com.github.melancholic.fintrace.feature.manage.resources.new_start_import
import com.github.melancholic.fintrace.feature.manage.resources.new_start_import_text
import com.github.melancholic.fintrace.feature.manage.resources.new_step
import com.github.melancholic.fintrace.feature.manage.resources.new_title
import com.github.melancholic.fintrace.feature.manage.resources.new_unknown
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import kotlin.time.Duration.Companion.seconds

// What can be done on the wizard.
class NewWorkspaceActions(
    val leave: () -> Unit = {},
    val name: (String) -> Unit = {},
    val currency: (String) -> Unit = {},
    val next: (NewStep) -> Unit = {},
    val back: () -> Unit = {},
    val skip: (NewStep) -> Unit = {},
    val create: () -> Unit = {},
    val retry: () -> Unit = {},
    val open: () -> Unit = {},
    val signIn: () -> Unit = {},
    val add: (NewStep) -> Unit = {},
    val edit: (NewStep, String) -> Unit = { _, _ -> },
    val remove: (NewStep, String) -> Unit = { _, _ -> },
    val editorName: (String) -> Unit = {},
    val editorIcon: (String?) -> Unit = {},
    val editorCurrency: (String) -> Unit = {},
    val editorBalance: (String) -> Unit = {},
    val saveEditor: () -> Unit = {},
    val closeEditor: () -> Unit = {},
    val removeEdited: () -> Unit = {},
    val history: (Boolean) -> Unit = {},
)

@Composable
fun NewWorkspaceScreen(
    onClose: () -> Unit,
    onSignIn: () -> Unit,
    onRefused: () -> Unit,
) {
    val model = koinViewModel<NewWorkspaceViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val defaults = newDefaults()
    LaunchedEffect(model) { model.start(defaults()) }
    val focus = LocalFocusManager.current
    LaunchedEffect(done) {
        if (done) {
            focus.clearFocus()
            onClose()
        }
    }
    // Nothing tells the app that the network is back: it asks while the page is looked at.
    val offline = (state as? NewWorkspaceState.Editing)?.offline == true
    val lifecycle = LocalLifecycleOwner.current
    if (offline) {
        LaunchedEffect(model, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    delay(5.seconds)
                    model.checkNetwork()
                }
            }
        }
    }
    NewWorkspaceContent(
        state,
        NewWorkspaceActions(
            leave = model::leave,
            name = model::name,
            currency = model::currency,
            next = model::next,
            back = { model.back() },
            skip = model::skip,
            create = model::create,
            retry = model::retry,
            open = model::openFailed,
            signIn = onSignIn,
            add = model::add,
            edit = model::edit,
            remove = model::remove,
            editorName = model::editorName,
            editorIcon = model::editorIcon,
            editorCurrency = model::editorCurrency,
            editorBalance = model::editorBalance,
            saveEditor = model::saveEditor,
            closeEditor = model::closeEditor,
            removeEdited = model::removeEdited,
            history = model::history,
        ),
    ) { import ->
        ImportFlow(
            ImportOrigin.New(import.name, import.currency),
            onClose = model::leave,
            onSignIn = onSignIn,
            onRefused = onRefused,
            back = { model.back() },
        )
    }
}

// The starting tree and accounts in the app's words, with keys of their own each time they are asked for.
@Composable
internal fun newDefaults(): () -> NewDefaults {
    val name = stringResource(Res.string.new_default_name)
    val numbered = stringResource(Res.string.new_default_name_numbered)
    val seeds = DEFAULT_EXPENSE + DEFAULT_INCOME + DEFAULT_ACCOUNTS
    val words: Map<StringResource, String> =
        (seeds + seeds.flatMap { it.children }).map { it.name }.associateWith { stringResource(it) }
    return {
        fun Seed.category(): NewCategory = NewCategory(newId(), words.getValue(this.name), icon, children.map { it.category() })
        NewDefaults(
            name,
            { numbered.replace("%1\$d", it.toString()) },
            DEFAULT_EXPENSE.map { it.category() },
            DEFAULT_INCOME.map { it.category() },
            DEFAULT_ACCOUNTS.map { NewAccount(newId(), words.getValue(it.name), it.icon, "", "0", follows = true) },
        )
    }
}

@Composable
fun NewWorkspaceContent(
    state: NewWorkspaceState,
    actions: NewWorkspaceActions,
    importPage: @Composable (NewWorkspaceState.Import) -> Unit = {},
) {
    if (state !is NewWorkspaceState.Editing && state !is NewWorkspaceState.Import) {
        NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = actions.leave)
    }
    when (state) {
        NewWorkspaceState.Loading -> Bare(actions.leave) { LoadingState(stringResource(Res.string.new_loading), it) }

        is NewWorkspaceState.Sending -> Bare(actions.leave) {
            LoadingState(
                stringResource(Res.string.new_creating, state.name),
                it,
                stringResource(Res.string.new_progress, state.sent, state.total),
            )
        }

        is NewWorkspaceState.Opening -> Bare(actions.leave) {
            val title = stringResource(Res.string.new_opening, state.name)
            LoadingState(title, it, stringResource(Res.string.new_opening_later, state.name).takeIf { state.waiting })
        }

        is NewWorkspaceState.Failed -> FailedPage(state, actions)

        is NewWorkspaceState.Editing -> Editing(state, actions)

        is NewWorkspaceState.Import -> importPage(state)
    }
}

@Composable
private fun Bare(onClose: () -> Unit, content: @Composable (Modifier) -> Unit) {
    PageScaffold("", actions = { Close(onClose) }) { insets -> content(Modifier.padding(insets)) }
}

@Composable
private fun Close(onClose: () -> Unit) {
    IconButton(onClose) {
        Icon(painterResource(FintraceIcons.x), stringResource(Res.string.new_close))
    }
}

@Composable
private fun FailedPage(state: NewWorkspaceState.Failed, actions: NewWorkspaceActions) {
    PageScaffold(state.name, actions = { Close(actions.leave) }) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        stringResource(Res.string.new_failed_title),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(stringResource(Res.string.new_failed_missing, missing(state.unsent)))
                    val blocked = state.blocked
                    if (blocked != null) {
                        Blocked(blocked, actions.signIn)
                    } else {
                        Text(why(state.refusal, state.unsent.size), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            ActionButton(stringResource(Res.string.new_retry), actions.retry, Modifier.fillMaxWidth())
            ActionButton(stringResource(Res.string.new_open_without), actions.open, Modifier.fillMaxWidth(), main = false)
        }
    }
}

@Composable
private fun missing(names: List<String>): String = if (names.size <= 6) {
    names.joinToString()
} else {
    stringResource(Res.string.new_failed_more, names.first(), names.size - 1)
}

@Composable
private fun why(refusal: Refusal?, count: Int): String = when {
    refusal != null -> stringResource(Res.string.new_failed_refused, refusal.traceId ?: refusal.code)
    count == 1 -> stringResource(Res.string.new_failed_no_answer_one)
    else -> stringResource(Res.string.new_failed_no_answer, count)
}

// Leads where the status strip does, when that is to sign in.
@Composable
private fun Blocked(stopped: Stopped, onSignIn: () -> Unit) {
    if (stopped == Stopped.SignInNeeded) {
        Text(
            stoppedText(stopped),
            Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onSignIn).heightIn(min = 48.dp)
                .wrapContentHeight().padding(horizontal = 4.dp),
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.labelLarge,
            textDecoration = TextDecoration.Underline,
        )
    } else {
        NameError(stoppedText(stopped))
    }
}

private enum class WizardOver { ICON, CURRENCY }

@Composable
private fun Editing(state: NewWorkspaceState.Editing, actions: NewWorkspaceActions) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun leave() {
        focus.clearFocus()
        if (state.edited) asking = true else actions.leave()
    }
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None)) {
        when {
            state.editor != null -> actions.closeEditor()
            state.step != NewStep.NAME -> actions.back()
            else -> leave()
        }
    }
    val editor = state.editor
    if (editor != null) {
        key(editor.key) { Editor(state, editor, actions) }
    } else {
        key(state.step) { Step(state, actions, ::leave) }
    }
    if (asking) {
        ConfirmDialog(
            stringResource(Res.string.new_leave_title),
            stringResource(Res.string.new_leave_text),
            stringResource(Res.string.new_leave),
            onConfirm = {
                asking = false
                actions.leave()
            },
            onDismiss = { asking = false },
        )
    }
}

@Composable
private fun Step(
    state: NewWorkspaceState.Editing,
    actions: NewWorkspaceActions,
    onClose: () -> Unit,
) {
    val last = state.step == NewStep.ACCOUNTS
    val focus = LocalFocusManager.current
    FormScaffold(
        onClose,
        header = {
            val title = when (state.step) {
                NewStep.NAME -> Res.string.new_title
                NewStep.EXPENSE -> Res.string.new_expense_title
                NewStep.INCOME -> Res.string.new_income_title
                NewStep.ACCOUNTS -> Res.string.new_accounts_title
            }
            val steps = if (state.step == NewStep.NAME && state.history) 2 else NewStep.entries.size
            StepHeader(stringResource(title), state.step.ordinal + 1, steps)
        },
        footer = {
            if (state.step == NewStep.NAME) {
                SharedButtons { share ->
                    if (!state.history && state.canCreateNow) {
                        ActionButton(
                            stringResource(Res.string.new_create_now),
                            {
                                focus.clearFocus()
                                actions.create()
                            },
                            share(1f),
                            main = false,
                            enabled = !state.offline,
                        )
                    }
                    ActionButton(
                        stringResource(Res.string.new_next),
                        {
                            focus.clearFocus()
                            actions.next(state.step)
                        },
                        share(1f),
                    )
                }
            } else {
                val ready = !last || !state.offline
                // "Create workspace" does not fit beside the other two: it has a line of its own.
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SharedButtons { share ->
                        ActionButton(stringResource(Res.string.new_back), actions.back, share(1f), main = false)
                        ActionButton(
                            stringResource(Res.string.new_skip),
                            { actions.skip(state.step) },
                            share(1f),
                            main = false,
                            enabled = ready,
                        )
                        if (!last) {
                            ActionButton(stringResource(Res.string.new_next), { actions.next(state.step) }, share(1.6f))
                        }
                    }
                    if (last) {
                        ActionButton(
                            stringResource(Res.string.new_create),
                            { actions.next(state.step) },
                            Modifier.fillMaxWidth(),
                            enabled = ready,
                        )
                    }
                }
            }
        },
    ) {
        when (state.step) {
            NewStep.NAME -> NameStep(state, actions)

            NewStep.EXPENSE, NewStep.INCOME -> {
                Lede(stringResource(Res.string.new_lede))
                Rows {
                    AddRow(stringResource(Res.string.new_add_category)) { actions.add(state.step) }
                    state.content.tree(state.step).forEach { category ->
                        HorizontalDivider()
                        CategoryRow(category, { actions.edit(state.step, category.key) }) { actions.remove(state.step, category.key) }
                    }
                }
            }

            NewStep.ACCOUNTS -> {
                if (state.offline) FormNote(stringResource(Res.string.new_offline))
                Lede(stringResource(Res.string.new_accounts_lede))
                Rows {
                    AddRow(stringResource(Res.string.new_add_account)) { actions.add(state.step) }
                    state.content.accounts.forEach { account ->
                        HorizontalDivider()
                        AccountRow(account, { actions.edit(state.step, account.key) }) { actions.remove(state.step, account.key) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StepHeader(
    title: String,
    at: Int,
    of: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FormTitle(title)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(of) {
                val colour = if (it < at) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                Box(Modifier.weight(1f).height(4.dp).background(colour, CircleShape))
            }
        }
        Text(
            stringResource(Res.string.new_step, at, of),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun NameStep(state: NewWorkspaceState.Editing, actions: NewWorkspaceActions) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val fields = state.refusal?.fields.orEmpty().map { it.substringAfterLast('.') }
    val nameRefused = fields.any { it == "name" || it == "workspaceName" }
    val currencyRefused = "defaultCurrency" in fields
    NameField(state, actions, state.nameProblem?.let { nameProblemText(it) }, nameRefused)
    CurrencyRowField(state.content.currency) {
        focus.clearFocus()
        choosing = true
    }
    if (currencyRefused) NameError(stringResource(Res.string.new_currency_refused))
    FormNote(stringResource(Res.string.new_currency_note))
    if (state.refusal != null && !nameRefused && !currencyRefused) {
        NameError(stringResource(Res.string.new_refused, state.refusal.traceId ?: state.refusal.code))
    }
    val blocked = state.blocked
    if (blocked != null) {
        Blocked(blocked, actions.signIn)
    } else if (state.unknownOutcome) {
        FormNote(stringResource(Res.string.new_unknown))
    }
    if (state.offline) FormNote(stringResource(Res.string.new_offline))
    Text(
        stringResource(Res.string.new_how),
        Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.bodySmall,
    )
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StartCard(
            stringResource(Res.string.new_start_empty),
            stringResource(Res.string.new_start_empty_text),
            chosen = !state.history,
        ) { actions.history(false) }
        StartCard(
            stringResource(Res.string.new_start_import),
            stringResource(Res.string.new_start_import_text),
            chosen = state.history,
        ) { actions.history(true) }
    }
    if (choosing) {
        CurrencySheet(
            used = emptyList(),
            state.content.currency,
            onChoose = {
                actions.currency(it)
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun StartCard(
    title: String,
    text: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary).takeIf { chosen },
    ) {
        Row(
            Modifier
                .selectable(selected = chosen, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = 56.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.labelLarge)
                Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            Box(Modifier.size(20.dp)) {
                if (chosen) {
                    Icon(
                        painterResource(FintraceIcons.check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun NameField(
    state: NewWorkspaceState.Editing,
    actions: NewWorkspaceActions,
    problem: String?,
    refused: Boolean,
) {
    val end = state.content.name.length
    // Only the suggestion is there to be typed over.
    val field = rememberTextFieldState(state.content.name, TextRange(if (state.suggested) 0 else end, end))
    LaunchedEffect(field) { snapshotFlow { field.text.toString() }.collect(actions.name) }
    var focused by remember { mutableStateOf(false) }
    // After the tap has put its cursor: the suggestion goes with the first key.
    LaunchedEffect(focused) { if (focused && state.suggested) field.edit { selection = TextRange(0, length) } }
    val label = stringResource(Res.string.new_name)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    label,
                    Modifier.clearAndSetSemantics {},
                    color = if (refused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                BasicTextField(
                    field,
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = label },
                    textStyle = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 3),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    inputTransformation = InputTransformation {
                        if (asCharSequence().contains('\n')) revertAllChanges()
                    },
                )
            }
        }
        val said = when {
            refused -> stringResource(Res.string.new_name_refused)
            else -> problem
        }
        said?.let { NameError(it) }
    }
}

@Composable
private fun Lede(text: String) {
    Text(text, Modifier.padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Rows(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column { content() }
    }
}

@Composable
private fun AddRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.shapes.small),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(FintraceIcons.plus), contentDescription = null, Modifier.size(20.dp))
        }
        Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun DraftRow(
    id: String,
    name: String,
    icon: String?,
    onClick: () -> Unit,
    onRemove: () -> Unit,
    note: String = "",
    end: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EntityIcon(id, name, icon)
            Column(Modifier.weight(1f)) {
                Text(name, style = MaterialTheme.typography.labelLarge)
                if (note.isNotEmpty()) {
                    Text(
                        note,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            end()
        }
        IconButton(onRemove) {
            Icon(
                painterResource(FintraceIcons.x),
                stringResource(Res.string.new_remove_named, name),
                Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CategoryRow(
    category: NewCategory,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) = DraftRow(category.key, category.name, category.icon, onClick, onRemove, note = category.children.joinToString { it.name })

@Composable
private fun AccountRow(
    account: NewAccount,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val amount: Amount? = AmountText(account.balance, signed = true).amount

    @Composable
    fun Balance() {
        if (amount == null) {
            Text(
                stringResource(Res.string.new_no_balance),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        } else {
            MoneyText(Money(amount, account.currency), style = MaterialTheme.typography.labelLarge)
        }
    }
    // Beside a name, large figures would leave it a letter a line.
    val below = LocalDensity.current.fontScale > 1.3f
    Column {
        DraftRow(account.key, account.name, account.icon, onClick, onRemove, note = account.currency) { if (!below) Balance() }
        if (below) Box(Modifier.padding(start = 68.dp, bottom = 8.dp)) { Balance() }
    }
}

@Composable
private fun Editor(
    state: NewWorkspaceState.Editing,
    editor: NewEditor,
    actions: NewWorkspaceActions,
) {
    var over by rememberSaveable { mutableStateOf<WizardOver?>(null) }
    val focus = LocalFocusManager.current
    fun open(next: WizardOver) {
        focus.clearFocus()
        over = next
    }
    if (over == WizardOver.ICON) {
        IconPicker(
            editor.key,
            editor.name.trim(),
            editor.icon,
            onUse = {
                actions.editorIcon(it)
                over = null
            },
            onClose = { over = null },
        )
        return
    }
    val account = editor.step == NewStep.ACCOUNTS
    val title = when {
        account && editor.adding -> Res.string.new_account_new
        account -> Res.string.new_account_edit
        editor.adding -> Res.string.category_new
        else -> Res.string.category_edit
    }
    val main = when {
        !editor.adding -> Res.string.new_done
        account -> Res.string.new_account_add
        else -> Res.string.category_add
    }
    fun then(action: () -> Unit) {
        focus.clearFocus()
        action()
    }
    FormScaffold(
        { then(actions.closeEditor) },
        header = { FormTitle(stringResource(title)) },
        footer = {
            SharedButtons { share ->
                if (!editor.adding) {
                    ActionButton(stringResource(Res.string.new_remove), { then(actions.removeEdited) }, share(1f), main = false)
                }
                ActionButton(stringResource(main), { then(actions.saveEditor) }, share(1.6f))
            }
        },
    ) {
        val problem = state.editorProblem
        NameCard(
            editor.key,
            editor.name,
            editor.icon,
            onName = actions.editorName,
            onIcon = { open(WizardOver.ICON) },
            problem = when (problem) {
                EditorProblem.REQUIRED -> NameProblem.REQUIRED
                EditorProblem.TOO_LONG -> NameProblem.TOO_LONG
                EditorProblem.CHARACTERS -> NameProblem.CHARACTERS
                EditorProblem.DUPLICATE, null -> null
            },
            autoFocus = editor.adding && editor.name.isEmpty(),
            error = if (problem == EditorProblem.DUPLICATE) stringResource(Res.string.new_duplicate) else null,
        )
        if (account) {
            CurrencyRowField(editor.currency) { open(WizardOver.CURRENCY) }
            OnItField(editor.balance, actions.editorBalance, editor.currency)
        } else if (state.depth == 1) {
            Subcategories(editor, actions)
        }
    }
    if (over == WizardOver.CURRENCY) {
        CurrencySheet(
            used = state.content.accounts.map { it.currency },
            editor.currency,
            onChoose = {
                actions.editorCurrency(it)
                over = null
            },
            onDismiss = { over = null },
        )
    }
}

@Composable
private fun Subcategories(editor: NewEditor, actions: NewWorkspaceActions) {
    Rows {
        Text(
            stringResource(Res.string.category_subcategories),
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        editor.children.forEach { child ->
            HorizontalDivider()
            CategoryRow(child, { actions.edit(editor.step, child.key) }) { actions.remove(editor.step, child.key) }
        }
        HorizontalDivider()
        AddRow(stringResource(Res.string.category_add_sub)) { actions.add(editor.step) }
    }
}
