package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.fakes.FakeWorld
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.forms.BalanceActions
import com.github.melancholic.fintrace.feature.forms.BalanceContent
import com.github.melancholic.fintrace.feature.forms.BalanceViewModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalTime

private suspend fun FakeWorld.cash(workspace: WorkspaceId) = ledger.accounts(workspace).first().first { it.name == "Cash" }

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
