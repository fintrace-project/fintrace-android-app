package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.accounts.resources.Res
import com.github.melancholic.fintrace.feature.accounts.resources.account_not_sent
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_archived
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_empty
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_loading
import com.github.melancholic.fintrace.feature.accounts.resources.accounts_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun AccountsScreen(onAccount: (AccountId) -> Unit) {
    val state by koinViewModel<AccountsViewModel>().state.collectAsStateWithLifecycle()
    AccountsContent(state, onAccount)
}

@Composable
fun AccountsContent(state: AccountsState, onAccount: (AccountId) -> Unit) {
    PageScaffold(stringResource(Res.string.accounts_title)) { insets ->
        when (state) {
            AccountsState.Loading -> Message(stringResource(Res.string.accounts_loading), insets)

            is AccountsState.Loaded ->
                if (state.live.isEmpty() && state.archived.isEmpty()) {
                    Message(stringResource(Res.string.accounts_empty), insets)
                } else {
                    AccountList(state, insets, onAccount)
                }
        }
    }
}

@Composable
private fun Message(text: String, insets: PaddingValues) {
    Box(Modifier.fillMaxSize().padding(insets).padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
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
                if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp))
                AccountRow(account, Modifier.clickable(role = Role.Button) { onAccount(account.id) })
            }
        }
    }
}

@Composable
private fun AccountRow(account: Account, modifier: Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 72.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EntityIcon(account.id.value, account.name, account.icon)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                account.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            BalanceText(account.balance, account.currency, style = MaterialTheme.typography.titleMedium)
            if (account.pending && account.balance.waiting == 0) {
                Text(
                    stringResource(Res.string.account_not_sent),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
