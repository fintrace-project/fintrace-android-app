package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.feature.overview.OverviewActions
import com.github.melancholic.fintrace.feature.overview.OverviewContent
import com.github.melancholic.fintrace.feature.overview.OverviewState
import com.github.melancholic.fintrace.feature.overview.Total
import kotlinx.coroutines.flow.first

@PreviewLightDark
@Composable
private fun Ordinary() = Overview(Scenario.ORDINARY)

@PreviewFontScale
@Composable
private fun ManyAccounts() = Overview(Scenario.MANY_ACCOUNTS)

// The page as its view model would make it, short of the choosing that is its own.
@Composable
private fun Overview(scenario: Scenario) = Preview(
    scenario,
    read = { workspace ->
        val accounts = ledger.accounts(workspace).first().filterNot { it.archived }
        val totals = checkNotNull(statistics.totals(workspace).first()).value
        OverviewState.Loaded(
            total = Total(totals.converted, totals.byCurrency, totals.ratesAsOf, age = null, withoutPending = false),
            tiles = accounts.take(4),
            accounts = accounts.size,
            latest = ledger.feed(workspace, 4).first().items,
            today = clock.today.value,
            writable = true,
        )
    },
    page = { OverviewContent(it, NOWHERE, onRetry = {}) },
)

private val NOWHERE = OverviewActions({}, {}, {}, {}, {}, {})
