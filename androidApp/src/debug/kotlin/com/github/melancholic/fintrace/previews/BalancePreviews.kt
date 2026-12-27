package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.bookingOf
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.forms.BalanceActions
import com.github.melancholic.fintrace.feature.forms.BalanceContent
import com.github.melancholic.fintrace.feature.forms.BalanceViewModel
import com.github.melancholic.fintrace.feature.forms.BookActions
import com.github.melancholic.fintrace.feature.forms.BookContent
import com.github.melancholic.fintrace.feature.forms.BookState
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalTime

private suspend fun FakeWorld.cash(workspace: WorkspaceId) = ledger.accounts(workspace).first().first { it.name == "Cash" }

@PreviewLightDark
@Composable
private fun Book() = Booked()

@PreviewFontScale
@Composable
private fun BookAtTextSizes() = Booked()

// Built by hand: the model's flows do not all answer at once.
@Composable
private fun Booked() = Preview(
    Scenario.ORDINARY,
    read = { workspace ->
        val account = cash(workspace)
        val balances = ledger.recordedBalances(account.id).first()
        val booking = bookingOf(account, balances, balances.first()) as Booking.Open
        val categories = ledger.categories(workspace).first()
        val others = categories.others(booking.kind)
        val tiles = categories.all.filter { it.kind == booking.kind && it.parentId != null }
        BookState.Form(booking, account.name, account.currency, balances.first().at, clock.today.value, categories, others, tiles, "")
    },
    page = { BookContent(it, BookActions({}, {}, {})) },
)

@PreviewLightDark
@Composable
private fun Record() = Recording()

@PreviewFontScale
@Composable
private fun RecordAtTextSizes() = Recording()

@Composable
private fun Recording() = Preview(
    Scenario.ORDINARY,
    read = { BalanceViewModel(cash(it).id, ledger, outbox, clock, SavedStateHandle(), MainScope()).state.value },
    page = { BalanceContent(it, BalanceActions({}, {}, {}, {}, {}, {}, { LocalTime(12, 0) })) },
)
