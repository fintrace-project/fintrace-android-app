package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.accounts.resources.Res
import com.github.melancholic.fintrace.feature.accounts.resources.account_not_sent
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_add
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_archived
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_empty
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_loading
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_title
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun AccountsScreen(onAccount: (AccountId) -> Unit, onAdd: () -> Unit) {
    val model = koinViewModel<AccountsViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    AccountsContent(state, onAccount, onAdd, onRetry = model::retry)
}

@Composable
fun AccountsContent(
    state: AccountsState,
    onAccount: (AccountId) -> Unit,
    onAdd: () -> Unit,
    onRetry: () -> Unit,
) {
    val writable = (state as? AccountsState.Loaded)?.writable == true
    PageScaffold(
        stringResource(Res.string.accounts_title),
        actions = {
            if (writable) {
                IconButton(onAdd) { Icon(painterResource(FintraceIcons.plus), stringResource(Res.string.accounts_add)) }
            }
        },
    ) { insets ->
        when (state) {
            AccountsState.Loading -> LoadingState(stringResource(Res.string.accounts_loading), Modifier.padding(insets))

            is AccountsState.NeverPulled -> FirstPullPage(state.stage, onRetry, Modifier.padding(insets))

            is AccountsState.Loaded ->
                if (state.live.isEmpty() && state.archived.isEmpty()) {
                    EmptyState(FintraceIcons.wallet, stringResource(Res.string.accounts_empty), Modifier.padding(insets)) {
                        if (writable) ActionButton(stringResource(Res.string.accounts_add), onAdd, Modifier.fillMaxWidth())
                    }
                } else {
                    AccountList(state, insets, onAccount)
                }
        }
    }
}

@Composable
private fun AccountList(
    state: AccountsState.Loaded,
    insets: PaddingValues,
    onAccount: (AccountId) -> Unit
) {
    LazyColumn(Modifier.fillMaxSize().padding(insets), contentPadding = PaddingValues(16.dp)) {
        if (state.live.isNotEmpty()) item { AccountCard(state.live, onAccount) }
        if (state.archived.isNotEmpty()) {
            item {
                Text(
                    stringResource(Res.string.accounts_archived),
                    Modifier.padding(start = 4.dp, top = 24.dp, bottom = 8.dp).semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            item { AccountCard(state.archived, onAccount) }
        }
    }
}

@Composable
private fun AccountCard(accounts: List<Account>, onAccount: (AccountId) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        Column {
            accounts.forEachIndexed { index, account ->
                if (index > 0) HorizontalDivider()
                AccountRow(account, Modifier.clickable(role = Role.Button) { onAccount(account.id) })
            }
        }
    }
}

@Composable
private fun AccountRow(account: Account, modifier: Modifier) {
    FigureRow(
        icon = { EntityIcon(account.id.value, account.name, account.icon) },
        text = {
            Column {
                Text(
                    account.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (account.pending && account.balance.waiting == 0) {
                    Text(
                        stringResource(Res.string.account_not_sent),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        figure = {
            BalanceText(account.balance, account.currency, style = MaterialTheme.typography.titleMedium, alignment = Alignment.End)
        },
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        gap = 12.dp,
        keepAtEdge = true,
    )
}
