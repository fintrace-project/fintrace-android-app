package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AnchorId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.FeedList
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.accounts.resources.Res
import com.github.melancholic.fintrace.feature.accounts.resources.account_archived
import com.github.melancholic.fintrace.feature.accounts.resources.account_archived_text
import com.github.melancholic.fintrace.feature.accounts.resources.account_edit
import com.github.melancholic.fintrace.feature.accounts.resources.account_gone
import com.github.melancholic.fintrace.feature.accounts.resources.account_no_entries
import com.github.melancholic.fintrace.feature.accounts.resources.account_not_saved
import com.github.melancholic.fintrace.feature.accounts.resources.account_record_balance
import com.github.melancholic.fintrace.feature.accounts.resources.account_restore
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_loading
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

// What an account's page leads to.
class AccountActions(
    val back: () -> Unit,
    val edit: () -> Unit,
    val recordBalance: () -> Unit,
    val entry: (FeedItem) -> Unit,
    val book: (AnchorId) -> Unit,
    val refused: () -> Unit = {},
)

class AccountPageActions(
    val older: () -> Unit,
    val retry: () -> Unit,
    val open: (AnchorId) -> Unit,
    val close: () -> Unit,
    val delete: (AnchorId) -> Unit,
    val restore: () -> Unit,
)

@Composable
fun AccountScreen(accountId: AccountId, actions: AccountActions) {
    val model = koinViewModel<AccountViewModel> { parametersOf(accountId.value) }
    val state by model.state.collectAsStateWithLifecycle()
    AccountContent(
        state,
        actions,
        AccountPageActions(model::older, model::retry, model::open, model::close, model::delete, model::restore),
    )
}

@Composable
fun AccountContent(
    state: AccountState,
    actions: AccountActions,
    page: AccountPageActions,
) {
    val loaded = state as? AccountState.Loaded
    PageScaffold(
        loaded?.account?.name.orEmpty(),
        onBack = actions.back,
        actions = {
            if (loaded?.writable == true) {
                IconButton(actions.edit) {
                    Icon(painterResource(FintraceIcons.pencil), stringResource(Res.string.account_edit))
                }
            }
        },
    ) { insets ->
        val modifier = Modifier.padding(insets)
        when (state) {
            AccountState.Loading -> LoadingState(stringResource(Res.string.accounts_loading), modifier)
            is AccountState.NeverPulled -> FirstPullPage(state.stage, page.retry, modifier)
            AccountState.Gone -> EmptyState(FintraceIcons.wallet, stringResource(Res.string.account_gone), modifier)
            is AccountState.Loaded -> Entries(state, actions, page, insets)
        }
    }
    loaded?.opened?.let { opened ->
        BalanceSheet(
            opened,
            today = loaded.today,
            failed = loaded.failed,
            onBook = {
                page.close()
                actions.book(opened.balance.id)
            },
            onDelete = { page.delete(opened.balance.id) },
            onDismiss = page.close,
            onRefused = {
                page.close()
                actions.refused()
            },
        )
    }
}

@Composable
private fun Entries(
    state: AccountState.Loaded,
    actions: AccountActions,
    page: AccountPageActions,
    insets: PaddingValues,
) {
    FeedList(
        planned = state.planned,
        past = state.past,
        today = state.today,
        hasOlder = state.hasOlder,
        onOlder = page.older,
        none = stringResource(Res.string.account_no_entries),
        modifier = Modifier.padding(insets),
        spent = state.spent,
        own = state.account.id,
        onOpen = actions.entry.takeIf { state.editable },
        onBalance = { balance: RecordedBalance -> page.open(balance.id) }.takeIf { state.writable },
        bookable = { it.id in state.bookable },
        header = { Header(state, actions.recordBalance, page.restore) },
    )
}

@Composable
private fun Header(
    state: AccountState.Loaded,
    onRecordBalance: () -> Unit,
    onRestore: () -> Unit
) {
    val archived = state.account.archived
    Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                BalanceText(state.account.balance, state.account.currency, style = MaterialTheme.typography.displayLarge)
                if (archived) Soft(stringResource(Res.string.account_archived))
            }
            if (state.editable) {
                Button(
                    if (archived) onRestore else onRecordBalance,
                    Modifier.heightIn(min = 48.dp),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary),
                ) {
                    if (archived) {
                        Icon(
                            painterResource(FintraceIcons.archiveRestore),
                            contentDescription = null,
                            Modifier.padding(end = 6.dp).size(18.dp)
                        )
                    }
                    Text(stringResource(if (archived) Res.string.account_restore else Res.string.account_record_balance))
                }
            }
        }
        if (state.failed && state.opened == null) {
            Text(
                stringResource(Res.string.account_not_saved),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        if (archived) Soft(stringResource(Res.string.account_archived_text))
    }
}

@Composable
private fun Soft(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
