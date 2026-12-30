package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.ChoiceRow
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.TileGrid
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.core.ui.formatShortMonth
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.pick_account_archived
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_every
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_show
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_show_all
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_show_one
import com.github.melancholic.fintrace.feature.statistics.resources.pick_all_time
import com.github.melancholic.fintrace.feature.statistics.resources.pick_currency
import com.github.melancholic.fintrace.feature.statistics.resources.pick_month
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_next
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_previous
import com.github.melancholic.fintrace.feature.statistics.resources.pick_years
import com.github.melancholic.fintrace.feature.statistics.resources.pick_years_earlier
import com.github.melancholic.fintrace.feature.statistics.resources.pick_years_later
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.YearMonth
import kotlinx.datetime.yearMonth
import org.jetbrains.compose.resources.stringResource

private const val YEARS = 12

private enum class Kind { MONTH, YEAR, ALL_TIME }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) = ModalBottomSheet(
    onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = MaterialTheme.colorScheme.surface,
    content = content,
)

@Composable
internal fun PeriodSheet(
    period: Period,
    today: LocalDate,
    onPick: (Period) -> Unit,
    onDismiss: () -> Unit
) = PickSheet(onDismiss) { PeriodChoice(period, today, onPick) }

@Composable
internal fun PeriodChoice(
    period: Period,
    today: LocalDate,
    onPick: (Period) -> Unit
) {
    var kind by rememberSaveable {
        mutableStateOf(
            when (period) {
                is Period.Month -> Kind.MONTH
                is Period.Year -> Kind.YEAR
                Period.AllTime -> Kind.ALL_TIME
            },
        )
    }
    val shown = (period as? Period.Dated)?.first?.year ?: today.year
    var year by rememberSaveable { mutableIntStateOf(shown) }
    var page by rememberSaveable { mutableIntStateOf((today.year - shown).coerceAtLeast(0) / YEARS) }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(stringResource(Res.string.pick_month), kind == Kind.MONTH) { kind = Kind.MONTH }
            Chip(stringResource(Res.string.pick_year), kind == Kind.YEAR) { kind = Kind.YEAR }
            // There is nothing further to choose.
            Chip(stringResource(Res.string.pick_all_time), kind == Kind.ALL_TIME) { onPick(Period.AllTime) }
        }
        when (kind) {
            Kind.MONTH -> {
                Stepper(
                    year.toString(),
                    before = stringResource(Res.string.pick_year_previous),
                    after = stringResource(Res.string.pick_year_next),
                    onBefore = { year-- },
                    onAfter = if (year < today.year) ({ year++ }) else null,
                )
                TileGrid(Month.entries.map { YearMonth(year, it) }) { month ->
                    Cell(
                        formatShortMonth(month),
                        chosen = period == Period.Month(month),
                        enabled = month <= today.yearMonth,
                        spoken = formatMonth(month),
                    ) { onPick(Period.Month(month)) }
                }
            }

            Kind.YEAR -> {
                val last = today.year - page * YEARS
                val first = last - YEARS + 1
                Stepper(
                    stringResource(Res.string.pick_years, first, last),
                    before = stringResource(Res.string.pick_years_earlier),
                    after = stringResource(Res.string.pick_years_later),
                    onBefore = { page++ },
                    onAfter = if (page > 0) ({ page-- }) else null,
                )
                TileGrid((first..last).toList()) {
                    Cell(it.toString(), chosen = period == Period.Year(it)) { onPick(Period.Year(it)) }
                }
            }

            Kind.ALL_TIME -> Unit
        }
    }
}

@Composable
private fun Chip(
    text: String,
    chosen: Boolean,
    onClick: () -> Unit
) = FilterChip(chosen, onClick, { Text(text) }, Modifier.heightIn(min = 48.dp))

@Composable
private fun Stepper(
    title: String,
    before: String,
    after: String,
    onBefore: () -> Unit,
    onAfter: (() -> Unit)?,
) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Arrow(before, forward = false, onBefore)
    Text(
        title,
        Modifier.weight(1f).semantics { heading() },
        fontWeight = FontWeight.Bold,
        style = MaterialTheme.typography.titleMedium,
        textAlign = TextAlign.Center,
    )
    Arrow(after, forward = true, onAfter)
}

@Composable
private fun Cell(
    text: String,
    chosen: Boolean,
    enabled: Boolean = true,
    spoken: String? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = chosen,
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().semantics { spoken?.let { contentDescription = it } },
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) colors.primary else Color.Transparent,
        contentColor = when {
            chosen -> colors.onPrimary
            enabled -> colors.onSurface
            else -> colors.onSurface.copy(alpha = 0.38f)
        },
    ) {
        Box(Modifier.heightIn(min = 48.dp).padding(4.dp), contentAlignment = Alignment.Center) {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
internal fun AccountsSheet(
    pick: StatisticsPick,
    onShow: (StatisticsFilter) -> Unit,
    onDismiss: () -> Unit
) = PickSheet(onDismiss) { AccountsChoice(pick, onShow) }

// Nothing changes until the button: every row tapped would else ask Core anew.
@Composable
internal fun ColumnScope.AccountsChoice(pick: StatisticsPick, onShow: (StatisticsFilter) -> Unit) {
    var ids by rememberSaveable { mutableStateOf(pick.picked.joinToString(",") { it.id.value }) }
    var currency by rememberSaveable { mutableStateOf(pick.filter.currency) }
    val draft = ids.split(',').filter { it.isNotEmpty() }.map(::AccountId).toSet()
    fun keep(next: Set<AccountId>) {
        ids = next.joinToString(",") { it.value }
    }
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Heading(stringResource(Res.string.pick_accounts), Modifier.weight(1f))
            TextButton({ keep(emptySet()) }, Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(Res.string.pick_accounts_every))
            }
        }
        pick.accounts.forEach { account ->
            val chosen = account.id in draft
            ChoiceRow(chosen, { keep(if (chosen) draft - account.id else draft + account.id) }) {
                EntityIcon(account.id.value, account.name, account.icon)
                Text(
                    if (account.archived) stringResource(Res.string.pick_account_archived, account.name) else account.name,
                    Modifier.weight(1f),
                    fontWeight = if (chosen) FontWeight.Bold else null,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
        val currencies = currencyChoices(pick.accounts, draft, pick.defaultCurrency)
        if (currencies.isNotEmpty()) {
            val shown = pick.copy(filter = pick.filter.copy(currency = currency)).currency
            Heading(stringResource(Res.string.pick_currency), Modifier.padding(start = 20.dp, top = 12.dp))
            FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                currencies.forEach { code ->
                    Chip(code, code == shown) { currency = code.takeUnless { it == pick.defaultCurrency } }
                }
            }
        }
    }
    ActionButton(
        // Not plurals: the phone's locale picks their form, and the text is English.
        when (draft.size) {
            0 -> stringResource(Res.string.pick_accounts_show_all)
            1 -> stringResource(Res.string.pick_accounts_show_one)
            else -> stringResource(Res.string.pick_accounts_show, draft.size)
        },
        { onShow(StatisticsFilter(draft, currency)) },
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun Heading(text: String, modifier: Modifier) =
    Text(text, modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
