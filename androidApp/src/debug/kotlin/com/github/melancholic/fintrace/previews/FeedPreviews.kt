package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.planned
import com.github.melancholic.fintrace.feature.feed.FeedContent
import com.github.melancholic.fintrace.feature.feed.FeedState
import kotlinx.coroutines.flow.first

@PreviewLightDark
@Composable
private fun Ordinary() = Feed(Scenario.ORDINARY)

@PreviewLightDark
@Composable
private fun Pending() = Feed(Scenario.PENDING)

@PreviewFontScale
@Composable
private fun LongText() = Feed(Scenario.LONG_TEXT)

@Composable
private fun Feed(scenario: Scenario) = Preview(
    scenario,
    read = { workspace ->
        val page = ledger.feed(workspace, limit = 20).first()
        val (planned, past) = page.items.partition { it.planned }
        val days = past.map { it.at.day }.distinct()
        val spent = days.associateWith { listOf(Money(Amount(420_000), "EUR")) }
        FeedState.Loaded(editable = true, clock.today.value, planned, past, hasOlder = false, spent)
    },
    page = { FeedContent(it, onEntry = {}, onOlder = {}, onRetry = {}) },
)
