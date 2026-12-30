package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.domain.Stopped
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.stoppedText
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.accounts_gone_text
import com.github.melancholic.fintrace.feature.statistics.resources.accounts_gone_title
import com.github.melancholic.fintrace.feature.statistics.resources.no_accounts_text
import com.github.melancholic.fintrace.feature.statistics.resources.no_accounts_title
import com.github.melancholic.fintrace.feature.statistics.resources.not_held_go
import com.github.melancholic.fintrace.feature.statistics.resources.not_held_text
import com.github.melancholic.fintrace.feature.statistics.resources.not_held_title
import com.github.melancholic.fintrace.feature.statistics.resources.nothing_first
import com.github.melancholic.fintrace.feature.statistics.resources.nothing_text
import com.github.melancholic.fintrace.feature.statistics.resources.nothing_text_ever
import com.github.melancholic.fintrace.feature.statistics.resources.nothing_title
import com.github.melancholic.fintrace.feature.statistics.resources.nothing_title_ever
import com.github.melancholic.fintrace.feature.statistics.resources.pick_all_time
import org.jetbrains.compose.resources.stringResource

// A message in place of a page's cards, under the pickers where picking can help.
@Composable
internal fun InsteadPage(
    instead: Instead,
    pick: StatisticsPick,
    onPeriod: (Period) -> Unit,
    onFilter: (StatisticsFilter) -> Unit,
    onRefresh: () -> Unit,
    header: @Composable () -> Unit = {}, // the page's own choices, under the pickers
    missing: Period = pick.period, // what is not held, where a page reads more than what was picked
) {
    when (instead) {
        is Instead.Pulling -> FirstPullPage(instead.stage, onRefresh)

        Instead.NoAccounts -> NoAccountsPage()

        is Instead.NotHeld -> UnderPickers(pick, onPeriod, onFilter, header) {
            NotHeldPage(missing, instead, onPeriod)
        }

        Instead.AccountsGone -> UnderPickers(pick, onPeriod, onFilter, header) { AccountsGonePage() }
    }
}

// Scrolls as one, for a screen too low for it and for the pull that refreshes. [content] must not scroll itself.
@Composable
internal fun UnderPickers(
    pick: StatisticsPick,
    onPeriod: (Period) -> Unit,
    onFilter: (StatisticsFilter) -> Unit,
    header: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PickControls(pick, onPeriod, onFilter)
                header()
            }
            content()
            // Holds the content in the middle of what the pickers leave.
            Spacer(Modifier)
        }
    }
}

@Composable
private fun NotHeldPage(
    period: Period,
    missing: Instead.NotHeld,
    onPeriod: (Period) -> Unit,
) {
    EmptyState(
        FintraceIcons.cloudOff,
        stringResource(Res.string.not_held_title, periodName(period)),
        text = stringResource(Res.string.not_held_text),
    ) {
        if (missing.why != Stopped.Offline) {
            Text(stoppedText(missing.why), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        }
        missing.goTo?.let {
            ActionButton(
                stringResource(Res.string.not_held_go, periodName(it)),
                { onPeriod(it) },
                Modifier.fillMaxWidth(),
                main = false,
            )
        }
    }
}

@Composable
private fun NoAccountsPage() {
    EmptyState(
        FintraceIcons.wallet,
        stringResource(Res.string.no_accounts_title),
        text = stringResource(Res.string.no_accounts_text),
    )
}

@Composable
private fun AccountsGonePage() {
    EmptyState(
        FintraceIcons.wallet,
        stringResource(Res.string.accounts_gone_title),
        text = stringResource(Res.string.accounts_gone_text),
    )
}

@Composable
private fun nothingTitle(period: Period): String = if (period is Period.AllTime) {
    stringResource(Res.string.nothing_title_ever)
} else {
    stringResource(Res.string.nothing_title, periodName(period))
}

@Composable
private fun nothingText(period: Period, nothing: NoEntries): String {
    val text = stringResource(if (period is Period.AllTime) Res.string.nothing_text_ever else Res.string.nothing_text)
    val first = nothing.firstEntries?.let { stringResource(Res.string.nothing_first, formatMonth(it)) }
    return listOfNotNull(text, first).joinToString(" ")
}

// For UnderPickers, which scrolls it.
@Composable
internal fun NothingPage(period: Period, nothing: NoEntries) {
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            nothingTitle(period),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        Text(
            nothingText(period, nothing),
            Modifier.widthIn(max = 300.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
internal fun NothingCard(period: Period, nothing: NoEntries) {
    StatisticsCard(nothingTitle(period)) {
        Text(nothingText(period, nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun periodName(period: Period): String = when (period) {
    is Period.Month -> formatMonth(period.month)
    is Period.Year -> period.year.toString()
    Period.AllTime -> stringResource(Res.string.pick_all_time)
}
