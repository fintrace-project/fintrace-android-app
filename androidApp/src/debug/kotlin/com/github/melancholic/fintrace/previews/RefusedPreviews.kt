package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.manage.RefusedContent
import com.github.melancholic.fintrace.feature.manage.RefusedState
import com.github.melancholic.fintrace.feature.manage.RefusedViewModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first

@PreviewLightDark
@Composable
private fun Refused() = RefusedPage(Scenario.REFUSED)

@PreviewFontScale
@Composable
private fun RefusedAtTextSizes() = RefusedPage(Scenario.REFUSED)

@PreviewLightDark
@Composable
private fun NothingRefused() = RefusedPage(Scenario.ORDINARY)

@Composable
private fun RefusedPage(scenario: Scenario) = Preview(
    scenario,
    read = { RefusedViewModel(ledger, outbox, clock, MainScope()).state.first { it !is RefusedState.Loading } },
    page = { RefusedContent(it, back = {}, onEdit = {}, onResend = {}, onDiscard = {}) },
)
