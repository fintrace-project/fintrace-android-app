package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.forms.EntryActions
import com.github.melancholic.fintrace.feature.forms.EntryContent
import com.github.melancholic.fintrace.feature.forms.EntryMode
import com.github.melancholic.fintrace.feature.forms.EntryRequest
import com.github.melancholic.fintrace.feature.forms.EntryViewModel
import kotlinx.coroutines.MainScope
import kotlinx.datetime.LocalTime

@PreviewLightDark
@Composable
private fun Expense() = Entry(EntryRequest())

@PreviewFontScale
@Composable
private fun ExpenseAtTextSizes() = Entry(EntryRequest())

@PreviewLightDark
@Composable
private fun Transfer() = Entry(EntryRequest(transfer = true))

// The refused expense whose category was archived.
@PreviewLightDark
@Composable
private fun CorrectingAnEntry() = Entry(EntryRequest(mode = EntryMode.CORRECT, id = "4"), Scenario.REFUSED)

@Composable
private fun Entry(request: EntryRequest, scenario: Scenario = Scenario.ORDINARY) = Preview(
    scenario,
    // The fakes answer at once, so the form is filled by the time it is read.
    read = { EntryViewModel(request, ledger, outbox, clock, SavedStateHandle(), MainScope()).state.value },
    page = { EntryContent(it, NONE) },
)

private val NONE = EntryActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { LocalTime(12, 0) })
