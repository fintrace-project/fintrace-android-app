package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import kotlinx.datetime.LocalDate

/**
 * A feed by days, with what is planned folded into one line above the rest.
 * [own] is the account whose feed it is, as in [FeedRow]. A recorded balance and its difference open [onBalance].
 * [spent] is what stands in a day's heading, from [FeedSpending].
 */
@Composable
fun FeedList(
    planned: List<FeedItem>,
    past: List<FeedItem>,
    today: LocalDate,
    hasOlder: Boolean,
    onOlder: () -> Unit,
    none: String,
    modifier: Modifier = Modifier,
    spent: Map<LocalDate, List<Money>> = emptyMap(),
    own: AccountId? = null,
    onOpen: ((FeedItem) -> Unit)? = null,
    onBalance: ((RecordedBalance) -> Unit)? = null,
    bookable: (RecordedBalance) -> Boolean = { false },
    header: (@Composable () -> Unit)? = null,
) {
    var plannedOpen by rememberSaveable { mutableStateOf(false) }
    val days: LazyListScope.(String, List<FeedItem>) -> Unit = { list, entries ->
        // A day can be in both lists: a balance recorded in a zone ahead is past, while an entry of that day is planned.
        items(entries.groupBy { it.at.day }.toList(), key = { "$list-${it.first}" }) { (day, ofDay) ->
            DayPanel(day, today, spent = spent[day].orEmpty()) {
                ofDay.forEach { entry ->
                    val balance = entry as? RecordedBalance
                    val openBalance: (() -> Unit)? = balance?.let { onBalance?.let { open -> { open(balance) } } }
                    FeedRow(
                        entry,
                        today,
                        own = own,
                        onOpen = openBalance ?: onOpen?.takeIf { balance == null }?.let { open -> { open(entry) } },
                        onBook = openBalance,
                        bookable = balance != null && bookable(balance),
                    )
                }
            }
        }
    }
    LazyColumn(
        modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        header?.let { item("header") { it() } }
        if (planned.isNotEmpty()) {
            item("planned") {
                PlannedLine(
                    count = planned.size,
                    next = planned.minOf { it.at.day },
                    today = today,
                    open = plannedOpen,
                    onToggle = { plannedOpen = !plannedOpen },
                )
            }
            if (plannedOpen) days("planned", planned)
        }
        if (planned.isEmpty() && past.isEmpty()) {
            item("none") {
                Text(none, Modifier.fillMaxWidth().padding(horizontal = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        days("past", past)
        if (hasOlder) {
            item("older") {
                LaunchedEffect(planned.size + past.size) { onOlder() }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        }
    }
}
