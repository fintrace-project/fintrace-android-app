package com.github.melancholic.fintrace.feature.forms

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.AmountField
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.DateSheet
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.FormNote
import com.github.melancholic.fintrace.core.ui.FormScaffold
import com.github.melancholic.fintrace.core.ui.FormTitle
import com.github.melancholic.fintrace.core.ui.Pill
import com.github.melancholic.fintrace.core.ui.RefusalNote
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.core.ui.notRefusedText
import com.github.melancholic.fintrace.core.ui.sendAgainText
import com.github.melancholic.fintrace.core.ui.shortDay
import com.github.melancholic.fintrace.core.ui.timeOnSendAgainText
import com.github.melancholic.fintrace.feature.forms.resources.Res
import com.github.melancholic.fintrace.feature.forms.resources.balance_account_archived
import com.github.melancholic.fintrace.feature.forms.resources.balance_account_gone
import com.github.melancholic.fintrace.feature.forms.resources.balance_amount
import com.github.melancholic.fintrace.feature.forms.resources.balance_before_last
import com.github.melancholic.fintrace.feature.forms.resources.balance_date_hint
import com.github.melancholic.fintrace.feature.forms.resources.balance_date_hint_last
import com.github.melancholic.fintrace.feature.forms.resources.balance_later
import com.github.melancholic.fintrace.feature.forms.resources.balance_record
import com.github.melancholic.fintrace.feature.forms.resources.balance_text
import com.github.melancholic.fintrace.feature.forms.resources.balance_time_on_record
import com.github.melancholic.fintrace.feature.forms.resources.balance_title
import com.github.melancholic.fintrace.feature.forms.resources.entry_loading
import com.github.melancholic.fintrace.feature.forms.resources.entry_now
import com.github.melancholic.fintrace.feature.forms.resources.entry_read_only_workspace
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class BalanceActions(
    val close: () -> Unit,
    val amount: (String) -> Unit,
    val now: () -> Unit,
    val day: (LocalDate) -> Unit,
    val time: (LocalTime) -> Unit,
    val save: () -> Unit,
    val clockTime: () -> LocalTime,
    val checkToday: () -> Unit = {},
)

@Composable
fun BalanceScreen(
    accountId: AccountId,
    onClose: () -> Unit,
    refused: Long? = null
) {
    val model = koinViewModel<BalanceViewModel> { parametersOf(accountId.value, refused?.toString().orEmpty()) }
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
    BalanceContent(
        state,
        BalanceActions(close, model::amount, model::now, model::day, model::time, model::save, model::clockTime, model::checkToday),
    )
}

@Composable
fun BalanceContent(state: BalanceState, actions: BalanceActions) {
    var picking by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val form = state as? BalanceState.Form
    FormScaffold(
        actions.close,
        header = { FormTitle(stringResource(Res.string.balance_title)) },
        footer = form?.let {
            {
                if (it.failed) Failure()
                val label = if (it.reason != null) sendAgainText() else stringResource(Res.string.balance_record)
                ActionButton(label, actions.save, Modifier.fillMaxWidth(), enabled = it.ready)
            }
        },
    ) {
        when (state) {
            BalanceState.Loading -> FormMessage(stringResource(Res.string.entry_loading))

            BalanceState.Gone -> FormMessage(stringResource(Res.string.balance_account_gone))

            BalanceState.Settled -> FormMessage(notRefusedText())

            BalanceState.ReadOnly -> FormMessage(stringResource(Res.string.entry_read_only_workspace))

            is BalanceState.Archived -> FormMessage(stringResource(Res.string.balance_account_archived, state.name))

            is BalanceState.Form -> Fields(state, actions, onDate = {
                focus.clearFocus()
                actions.checkToday()
                picking = true
            })
        }
    }
    if (form != null && picking) {
        Days(form, actions) { picking = false }
    }
}

@Composable
private fun Fields(
    state: BalanceState.Form,
    actions: BalanceActions,
    onDate: () -> Unit
) {
    val account = state.account
    state.reason?.let { RefusalNote(it) }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        FigureRow(
            icon = { EntityIcon(account.id.value, account.name, account.icon) },
            text = { Text(account.name, style = MaterialTheme.typography.labelLarge) },
            figure = { BalanceText(account.balance, account.currency) },
            modifier = Modifier.heightIn(min = 56.dp).padding(12.dp),
        )
    }
    AmountField(
        state.amount,
        actions.amount,
        currency = account.currency,
        label = stringResource(Res.string.balance_amount),
        autoFocus = state.reason == null && state.amount.isEmpty(),
        signed = true,
    )
    val day = state.day
    val time = state.time
    Pill(
        if (day == null || time == null) {
            stringResource(Res.string.entry_now)
        } else {
            "${shortDay(day, state.today)}, ${formatTime(LocalDateTime(day, time))}"
        },
        onDate,
    )
    state.problem?.let { problem ->
        val text = when (problem) {
            BalanceState.Problem.LATER -> stringResource(Res.string.balance_later)
            BalanceState.Problem.BEFORE_NEWEST -> newestText(state, Res.string.balance_before_last)
        }
        Text(
            text,
            Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall,
        )
    }
    FormNote(stringResource(Res.string.balance_text))
}

@Composable
private fun newestText(state: BalanceState.Form, text: StringResource): String {
    val newest = checkNotNull(state.newest)
    return stringResource(text, state.account.name, formatDate(newest.date, state.today), formatTime(newest))
}

@Composable
private fun Days(
    state: BalanceState.Form,
    actions: BalanceActions,
    onDismiss: () -> Unit
) {
    var hint = stringResource(Res.string.balance_date_hint)
    if (state.newest != null) hint += "\n" + newestText(state, Res.string.balance_date_hint_last)
    DateSheet(
        day = state.day,
        today = state.today,
        time = state.time ?: actions.clockTime(),
        timeText = state.time?.let { formatTime(LocalDateTime(state.today, it)) }
            ?: if (state.reason != null) {
                timeOnSendAgainText()
            } else {
                stringResource(Res.string.balance_time_on_record)
            },
        hint = hint,
        onNow = {
            actions.now()
            onDismiss()
        },
        onDay = {
            actions.day(it)
            onDismiss()
        },
        onTime = {
            actions.time(it)
            onDismiss()
        },
        onDismiss = onDismiss,
        selectable = { it <= state.today && (state.newest == null || it >= state.newest.date) },
    )
}
