package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.AccountId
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
import com.github.melancholic.fintrace.feature.accounts.resources.account_edit
import com.github.melancholic.fintrace.feature.accounts.resources.account_gone
import com.github.melancholic.fintrace.feature.accounts.resources.account_no_entries
import com.github.melancholic.fintrace.feature.accounts.resources.account_record_balance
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
    val book: (RecordedBalance) -> Unit,
)

@Composable
fun AccountScreen(accountId: AccountId, actions: AccountActions) {
    val model = koinViewModel<AccountViewModel> { parametersOf(accountId.value) }
    val state by model.state.collectAsStateWithLifecycle()
    AccountContent(state, actions, onOlder = model::older, onRetry = model::retry)
}

@Composable
fun AccountContent(
    state: AccountState,
    actions: AccountActions,
    onOlder: () -> Unit,
    onRetry: () -> Unit,
) {
    val loaded = state as? AccountState.Loaded
    PageScaffold(
        loaded?.account?.name.orEmpty(),
        onBack = actions.back,
        actions = {
            if (loaded?.editable == true) {
                IconButton(actions.edit) {
                    Icon(painterResource(FintraceIcons.pencil), stringResource(Res.string.account_edit))
                }
            }
        },
    ) { insets ->
        val page = Modifier.padding(insets)
        when (state) {
            AccountState.Loading -> LoadingState(stringResource(Res.string.accounts_loading), page)
            is AccountState.NeverPulled -> FirstPullPage(state.stage, onRetry, page)
            AccountState.Gone -> EmptyState(FintraceIcons.wallet, stringResource(Res.string.account_gone), page)
            is AccountState.Loaded -> Entries(state, actions, onOlder, insets)
        }
    }
}

@Composable
private fun Entries(
    state: AccountState.Loaded,
    actions: AccountActions,
    onOlder: () -> Unit,
    insets: PaddingValues,
) {
    FeedList(
        planned = state.planned,
        past = state.past,
        today = state.today,
        hasOlder = state.hasOlder,
        onOlder = onOlder,
        none = stringResource(Res.string.account_no_entries),
        modifier = Modifier.padding(insets),
        own = state.account.id,
        onOpen = actions.entry.takeIf { state.editable },
        // A recorded balance is only ever deleted, and that is not built yet.
        onBook = actions.book.takeIf { state.editable && !state.account.archived },
        header = { Header(state, actions.recordBalance) },
    )
}

@Composable
private fun Header(state: AccountState.Loaded, onRecordBalance: () -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        BalanceText(state.account.balance, state.account.currency, style = MaterialTheme.typography.displayLarge)
        if (state.editable && !state.account.archived) {
            Button(
                onRecordBalance,
                Modifier.heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary),
            ) {
                Text(stringResource(Res.string.account_record_balance))
            }
        }
    }
}
