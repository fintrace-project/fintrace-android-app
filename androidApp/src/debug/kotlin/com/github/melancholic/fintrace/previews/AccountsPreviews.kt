package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.accounts.AccountsContent
import com.github.melancholic.fintrace.feature.accounts.AccountsState
import kotlinx.coroutines.flow.first

@PreviewLightDark
@Composable
private fun Ordinary() = Accounts(Scenario.ORDINARY)

@PreviewLightDark
@Composable
private fun Pending() = Accounts(Scenario.PENDING)

@PreviewFontScale
@Composable
private fun LongText() = Accounts(Scenario.LONG_TEXT)

@Composable
private fun Accounts(scenario: Scenario) = Preview(
    scenario,
    read = { workspace ->
        val (archived, live) = ledger.accounts(workspace).first().partition { it.archived }
        AccountsState.Loaded(live, archived, writable = true)
    },
    page = { AccountsContent(it, onAccount = {}, onAdd = {}, onRetry = {}) },
)
