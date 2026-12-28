package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.RefusalReason
import com.github.melancholic.fintrace.core.ui.CurrencyRowField
import com.github.melancholic.fintrace.core.ui.CurrencySheet
import com.github.melancholic.fintrace.core.ui.DateSheet
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.FormTitle
import com.github.melancholic.fintrace.core.ui.IconPicker
import com.github.melancholic.fintrace.core.ui.ManageFooter
import com.github.melancholic.fintrace.core.ui.NameCard
import com.github.melancholic.fintrace.core.ui.OnItField
import com.github.melancholic.fintrace.core.ui.Pill
import com.github.melancholic.fintrace.core.ui.RefusalNote
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.core.ui.notRefusedText
import com.github.melancholic.fintrace.core.ui.sendAgainText
import com.github.melancholic.fintrace.core.ui.shortDay
import com.github.melancholic.fintrace.core.ui.timeOnSendAgainText
import com.github.melancholic.fintrace.feature.accounts.resources.Res
import com.github.melancholic.fintrace.feature.accounts.resources.account_add
import com.github.melancholic.fintrace.feature.accounts.resources.account_archived_closed
import com.github.melancholic.fintrace.feature.accounts.resources.account_closes_import
import com.github.melancholic.fintrace.feature.accounts.resources.account_currency_fixed
import com.github.melancholic.fintrace.feature.accounts.resources.account_currency_held
import com.github.melancholic.fintrace.feature.accounts.resources.account_currency_moves
import com.github.melancholic.fintrace.feature.accounts.resources.account_date_hint
import com.github.melancholic.fintrace.feature.accounts.resources.account_edit_title
import com.github.melancholic.fintrace.feature.accounts.resources.account_gone
import com.github.melancholic.fintrace.feature.accounts.resources.account_later
import com.github.melancholic.fintrace.feature.accounts.resources.account_new
import com.github.melancholic.fintrace.feature.accounts.resources.account_now
import com.github.melancholic.fintrace.feature.accounts.resources.account_on_it_hint
import com.github.melancholic.fintrace.feature.accounts.resources.account_read_only
import com.github.melancholic.fintrace.feature.accounts.resources.account_save
import com.github.melancholic.fintrace.feature.accounts.resources.account_time_on_add
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_loading
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

// What can be done on the form.
class AccountFormActions(
    val close: () -> Unit,
    val name: (String) -> Unit,
    val icon: (String?) -> Unit,
    val currency: (String) -> Unit,
    val value: (String) -> Unit,
    val now: () -> Unit,
    val day: (LocalDate) -> Unit,
    val time: (LocalTime) -> Unit,
    val save: () -> Unit,
    val archive: () -> Unit,
    val clockTime: () -> LocalTime, // where the time step starts from "Now"
    val checkToday: () -> Unit = {},
)

@Composable
fun AccountFormScreen(
    accountId: String?,
    onClose: () -> Unit,
    refused: Long? = null
) {
    val model = koinViewModel<AccountFormViewModel> { parametersOf(accountId.orEmpty(), refused?.toString().orEmpty()) }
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
    AccountFormContent(
        state,
        AccountFormActions(
            close = close,
            name = model::name,
            icon = model::icon,
            currency = model::currency,
            value = model::value,
            now = model::now,
            day = model::day,
            time = model::time,
            save = model::save,
            archive = model::archive,
            clockTime = model::clockTime,
            checkToday = model::checkToday,
        ),
    )
}

@Composable
fun AccountFormContent(state: AccountFormState, actions: AccountFormActions) {
    if (state is AccountFormState.Form) {
        AccountForm(state, actions)
        return
    }
    FormScaffold(actions.close, header = {}) {
        when (state) {
            AccountFormState.Loading -> FormMessage(stringResource(Res.string.accounts_loading))
            AccountFormState.Gone -> FormMessage(stringResource(Res.string.account_gone))
            AccountFormState.Settled -> FormMessage(notRefusedText())
            AccountFormState.Closed.Workspace -> FormMessage(stringResource(Res.string.account_read_only))
            is AccountFormState.Closed.Archived -> FormMessage(stringResource(Res.string.account_archived_closed, state.name))
            is AccountFormState.Form -> Unit
        }
    }
}

private enum class Over { ICON, CURRENCY, DATE }

@Composable
private fun AccountForm(state: AccountFormState.Form, actions: AccountFormActions) {
    var over by rememberSaveable { mutableStateOf<Over?>(null) }
    val focus = LocalFocusManager.current
    fun open(next: Over) {
        focus.clearFocus()
        if (next == Over.DATE) actions.checkToday()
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
        header = { FormTitle(stringResource(if (state.editing) Res.string.account_edit_title else Res.string.account_new)) },
        footer = {
            if (state.closesImport) {
                Box(Modifier.padding(bottom = 8.dp)) { FormNote(stringResource(Res.string.account_closes_import)) }
            }
            ManageFooter(
                when {
                    state.reason != null -> sendAgainText()
                    state.editing -> stringResource(Res.string.account_save)
                    else -> stringResource(Res.string.account_add)
                },
                onMain = actions.save,
                failed = state.failed,
                onArchive = actions.archive.takeIf { state.editing && state.reason == null },
                enabled = state.ready,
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
        CurrencyRowField(
            state.currency,
            onClick = if (state.editing || state.currencyNote == CurrencyNote.HELD) {
                null
            } else {
                { open(Over.CURRENCY) }
            },
        )
        state.currencyNote?.let {
            val note = when (it) {
                CurrencyNote.HELD -> Res.string.account_currency_held
                CurrencyNote.KEEPS_NUMBERS -> Res.string.account_currency_moves
            }
            FormNote(stringResource(note))
        }
        if (state.editing) {
            FormNote(stringResource(Res.string.account_currency_fixed))
        } else {
            OnItNow(state, actions, onDate = { open(Over.DATE) })
        }
    }
    when (over) {
        Over.CURRENCY -> CurrencySheet(
            state.used,
            state.currency,
            onChoose = {
                actions.currency(it)
                dismiss()
            },
            onDismiss = dismiss,
        )

        Over.DATE -> DateSheet(
            day = state.day,
            today = state.today,
            time = state.time ?: actions.clockTime(),
            timeText = state.time?.let { formatTime(LocalDateTime(state.today, it)) }
                ?: if (state.reason != null) {
                    timeOnSendAgainText()
                } else {
                    stringResource(Res.string.account_time_on_add)
                },
            hint = stringResource(Res.string.account_date_hint),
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
            selectable = { it <= state.today },
        )

        else -> Unit
    }
}

@Composable
private fun OnItNow(
    state: AccountFormState.Form,
    actions: AccountFormActions,
    onDate: () -> Unit,
) {
    OnItField(state.value, actions.value, state.currency)
    val day = state.day
    val time = state.time
    Pill(
        if (day == null || time == null) {
            stringResource(Res.string.account_now)
        } else {
            "${shortDay(day, state.today)}, ${formatTime(LocalDateTime(day, time))}"
        },
        onDate,
    )
    if (state.later) {
        Text(
            stringResource(Res.string.account_later),
            Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    FormNote(stringResource(Res.string.account_on_it_hint))
}
