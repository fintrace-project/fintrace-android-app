package com.github.melancholic.fintrace.feature.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Period
import com.github.melancholic.fintrace.core.domain.StatisticsFilter
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.Pill
import com.github.melancholic.fintrace.core.ui.formatMonth
import com.github.melancholic.fintrace.feature.statistics.resources.Res
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_all
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_change
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_count
import com.github.melancholic.fintrace.feature.statistics.resources.pick_accounts_gone
import com.github.melancholic.fintrace.feature.statistics.resources.pick_all_time
import com.github.melancholic.fintrace.feature.statistics.resources.pick_month_after
import com.github.melancholic.fintrace.feature.statistics.resources.pick_month_before
import com.github.melancholic.fintrace.feature.statistics.resources.pick_period_change
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_after
import com.github.melancholic.fintrace.feature.statistics.resources.pick_year_before
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private enum class Sheet { PERIOD, ACCOUNTS }

// The period and the accounts at the top of every statistics page, with their sheets.
@Composable
fun PickControls(
    pick: StatisticsPick,
    onPeriod: (Period) -> Unit,
    onFilter: (StatisticsFilter) -> Unit,
    modifier: Modifier = Modifier,
) {
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PeriodBar(pick, onPeriod, onOpen = { sheet = Sheet.PERIOD })
        AccountsButton(pick, onClick = { sheet = Sheet.ACCOUNTS })
    }
    val close = { sheet = null }
    when (sheet) {
        Sheet.PERIOD -> PeriodSheet(
            pick.period,
            pick.today,
            onPick = {
                close()
                onPeriod(it)
            },
            onDismiss = close,
        )

        Sheet.ACCOUNTS -> AccountsSheet(
            pick,
            onShow = {
                close()
                onFilter(it)
            },
            onDismiss = close,
        )

        null -> Unit
    }
}

@Composable
private fun PeriodBar(
    pick: StatisticsPick,
    onPeriod: (Period) -> Unit,
    onOpen: () -> Unit
) {
    val year = pick.period is Period.Year
    val name = when (val period = pick.period) {
        is Period.Month -> formatMonth(period.month)
        is Period.Year -> period.year.toString()
        Period.AllTime -> stringResource(Res.string.pick_all_time)
    }
    val change = stringResource(Res.string.pick_period_change)
    Surface(Modifier.fillMaxWidth(), shape = CircleShape) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val dated = pick.period is Period.Dated
            if (dated) {
                Arrow(
                    stringResource(if (year) Res.string.pick_year_before else Res.string.pick_month_before),
                    forward = false,
                    onClick = pick.previous?.let { { onPeriod(it) } },
                )
            }
            TextButton(
                onOpen,
                Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                    role = Role.Button
                    onClick(label = change, action = null)
                },
            ) {
                Text(
                    name,
                    Modifier.weight(1f, fill = false),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.size(6.dp))
                Icon(
                    painterResource(FintraceIcons.chevronDown),
                    contentDescription = null,
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
            }
            if (dated) {
                Arrow(
                    stringResource(if (year) Res.string.pick_year_after else Res.string.pick_month_after),
                    forward = true,
                    onClick = pick.next?.let { { onPeriod(it) } },
                )
            }
        }
    }
}

// Shut, not gone, with nowhere to step.
@Composable
internal fun Arrow(
    name: String,
    forward: Boolean,
    onClick: (() -> Unit)?
) {
    IconButton({ onClick?.invoke() }, enabled = onClick != null) {
        Icon(
            painterResource(FintraceIcons.chevronRight),
            contentDescription = name,
            Modifier.rotate(if (forward) 0f else 180f),
        )
    }
}

@Composable
private fun AccountsButton(pick: StatisticsPick, onClick: () -> Unit) {
    val picked = pick.picked
    val text = when {
        pick.filter.accounts.isEmpty() -> stringResource(Res.string.pick_accounts_all)
        picked.isEmpty() -> stringResource(Res.string.pick_accounts_gone)
        picked.size == 1 -> picked.single().name
        else -> stringResource(Res.string.pick_accounts_count, picked.size)
    }
    val change = stringResource(Res.string.pick_accounts_change)
    Pill(
        text,
        onClick,
        Modifier.semantics { onClick(label = change, action = null) },
        icon = FintraceIcons.wallet,
    )
}
