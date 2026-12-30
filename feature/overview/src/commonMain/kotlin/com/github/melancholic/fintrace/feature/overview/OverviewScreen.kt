package com.github.melancholic.fintrace.feature.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FeedRow
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.balanceFigure
import com.github.melancholic.fintrace.core.ui.englishPluralStringResource
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.feature.overview.resources.Res
import com.github.melancholic.fintrace.feature.overview.resources.ago_days
import com.github.melancholic.fintrace.feature.overview.resources.ago_hours
import com.github.melancholic.fintrace.feature.overview.resources.ago_minutes
import com.github.melancholic.fintrace.feature.overview.resources.ago_now
import com.github.melancholic.fintrace.feature.overview.resources.empty_add_account
import com.github.melancholic.fintrace.feature.overview.resources.empty_import
import com.github.melancholic.fintrace.feature.overview.resources.empty_import_note
import com.github.melancholic.fintrace.feature.overview.resources.empty_text
import com.github.melancholic.fintrace.feature.overview.resources.empty_title
import com.github.melancholic.fintrace.feature.overview.resources.overview_accounts
import com.github.melancholic.fintrace.feature.overview.resources.overview_all
import com.github.melancholic.fintrace.feature.overview.resources.overview_all_count
import com.github.melancholic.fintrace.feature.overview.resources.overview_latest
import com.github.melancholic.fintrace.feature.overview.resources.overview_no_entries
import com.github.melancholic.fintrace.feature.overview.resources.overview_only_planned
import com.github.melancholic.fintrace.feature.overview.resources.total_as_of
import com.github.melancholic.fintrace.feature.overview.resources.total_at_rates
import com.github.melancholic.fintrace.feature.overview.resources.total_title
import com.github.melancholic.fintrace.feature.overview.resources.total_without_pending
import com.github.melancholic.fintrace.feature.overview.resources.total_without_rate
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

// What the overview leads to.
class OverviewActions(
    val addAccount: () -> Unit,
    val importHistory: (WorkspaceId) -> Unit,
    val account: (AccountId) -> Unit,
    val allAccounts: () -> Unit,
    val allEntries: () -> Unit,
    val entry: (FeedItem) -> Unit,
)

@Composable
fun OverviewScreen(actions: OverviewActions) {
    val model = koinViewModel<OverviewViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    OverviewContent(state, actions, onRetry = model::retry)
}

@Composable
fun OverviewContent(
    state: OverviewState,
    actions: OverviewActions,
    onRetry: () -> Unit,
) {
    val page = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
    when (state) {
        OverviewState.Loading -> Unit
        is OverviewState.NeverPulled -> FirstPullPage(state.stage, onRetry, page)
        is OverviewState.Empty -> Empty(state, actions, page)
        is OverviewState.Loaded -> Overview(state, actions, page)
    }
}

@Composable
private fun Empty(
    state: OverviewState.Empty,
    actions: OverviewActions,
    modifier: Modifier,
) {
    EmptyState(
        FintraceIcons.wallet,
        stringResource(Res.string.empty_title),
        modifier,
        stringResource(Res.string.empty_text).takeIf { state.writable },
    ) {
        if (state.writable) {
            ActionButton(stringResource(Res.string.empty_add_account), actions.addAccount, Modifier.fillMaxWidth())
        }
        if (state.canImport) {
            ActionButton(
                stringResource(Res.string.empty_import),
                { actions.importHistory(state.workspace) },
                Modifier.fillMaxWidth(),
                main = false,
            )
            Text(
                stringResource(Res.string.empty_import_note),
                Modifier.fillMaxWidth()
                    .background(FintraceTheme.colors.warningSoft, MaterialTheme.shapes.medium)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                color = FintraceTheme.colors.onWarningSoft,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun Overview(
    state: OverviewState.Loaded,
    actions: OverviewActions,
    modifier: Modifier,
) {
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (state.total != null) item("total") { TotalHead(state.total, state.today) }
        if (state.tiles.isNotEmpty()) {
            item("accounts") {
                Column {
                    val all = if (state.accounts > state.tiles.size) {
                        stringResource(Res.string.overview_all_count, state.accounts)
                    } else {
                        stringResource(Res.string.overview_all)
                    }
                    SectionHead(stringResource(Res.string.overview_accounts), all, actions.allAccounts, Modifier.padding(horizontal = 4.dp))
                    AccountTiles(state.tiles, actions.account)
                }
            }
        }
        item("latest") { Latest(state, actions) }
    }
}

@Composable
private fun TotalHead(total: Total, today: LocalDate) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    val converted = total.converted
    val single = total.byCurrency.singleOrNull()
    val age = total.age
    val label = when {
        age != null -> {
            val at = if (age.at.date == today) formatTime(age.at) else formatDate(age.at.date, today)
            stringResource(Res.string.total_as_of, at, ago(age))
        }

        total.ratesAsOf != null && converted != null &&
            total.byCurrency.any { it.currency != converted.currency && it.currency !in total.withoutRate } ->
            stringResource(Res.string.total_at_rates, formatDate(total.ratesAsOf, today))

        else -> stringResource(Res.string.total_title)
    }
    Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = soft, style = MaterialTheme.typography.bodySmall)
        val large = converted ?: single
        if (large != null) MoneyText(large, style = MaterialTheme.typography.displayLarge)
        if (total.withoutRate.isNotEmpty()) {
            Text(
                stringResource(Res.string.total_without_rate, total.withoutRate.joinToString(" · ")),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (total.withoutPending) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(FintraceIcons.clock), contentDescription = null, Modifier.size(14.dp))
                Text(
                    stringResource(Res.string.total_without_pending),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (total.byCurrency.size > 1) {
            FlowRow(
                Modifier.padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                total.byCurrency.forEach { money ->
                    Surface(shape = CircleShape) {
                        MoneyText(
                            money,
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ago(age: Age): String = age.ago.toComponents { days, hours, minutes, _, _ ->
    when {
        days > 0 -> englishPluralStringResource(Res.plurals.ago_days, days.toInt(), days.toInt())
        hours > 0 -> stringResource(Res.string.ago_hours, hours)
        minutes > 0 -> stringResource(Res.string.ago_minutes, minutes)
        else -> stringResource(Res.string.ago_now)
    }
}

@Composable
private fun SectionHead(
    title: String,
    link: String,
    onLink: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        TextButton(onLink, Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp), contentPadding = PaddingValues(start = 8.dp)) {
            Text(link)
        }
    }
}

// Two to a row while both can hold their figures whole, one to a row otherwise: large text, or a large amount.
@Composable
private fun AccountTiles(accounts: List<Account>, onAccount: (AccountId) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.titleMedium
        val inside = with(LocalDensity.current) { ((maxWidth - TILE_GAP) / 2 - TILE_PADDING * 2).roundToPx() }
        val figures = accounts.map { balanceFigure(it.balance, it.currency) }
        val paired = figures.all { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= inside }
        Column(verticalArrangement = Arrangement.spacedBy(TILE_GAP)) {
            if (paired) {
                accounts.chunked(2).forEach { pair ->
                    Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(TILE_GAP)) {
                        pair.forEach { Tile(it, onAccount, Modifier.weight(1f).fillMaxHeight()) }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                accounts.forEach { WideTile(it, onAccount) }
            }
        }
    }
}

@Composable
private fun Tile(
    account: Account,
    onAccount: (AccountId) -> Unit,
    modifier: Modifier,
) {
    Surface({ onAccount(account.id) }, modifier.semantics { role = Role.Button }, shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.heightIn(min = 118.dp).padding(TILE_PADDING), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            EntityIcon(account.id.value, account.name, account.icon, size = 36.dp)
            Name(account.name)
            Box(Modifier.weight(1f), contentAlignment = Alignment.BottomStart) {
                BalanceText(account.balance, account.currency, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun WideTile(account: Account, onAccount: (AccountId) -> Unit) {
    Surface({ onAccount(account.id) }, Modifier.fillMaxWidth().semantics { role = Role.Button }, shape = MaterialTheme.shapes.extraLarge) {
        Row(Modifier.padding(TILE_PADDING), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            EntityIcon(account.id.value, account.name, account.icon, size = 36.dp)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Name(account.name)
                BalanceText(account.balance, account.currency, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

@Composable
private fun Name(name: String) {
    Text(
        name,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.Medium,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun Latest(state: OverviewState.Loaded, actions: OverviewActions) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionHead(
                stringResource(Res.string.overview_latest),
                stringResource(Res.string.overview_all),
                actions.allEntries,
                Modifier.padding(horizontal = 8.dp),
            )
            if (state.latest.isEmpty()) {
                Text(
                    stringResource(if (state.onlyPlanned) Res.string.overview_only_planned else Res.string.overview_no_entries),
                    Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            state.latest.forEach { entry ->
                FeedRow(
                    entry,
                    state.today,
                    dated = true,
                    onOpen = if (state.writable) ({ actions.entry(entry) }) else null,
                )
            }
        }
    }
}

private val TILE_GAP = 10.dp
private val TILE_PADDING = 14.dp
