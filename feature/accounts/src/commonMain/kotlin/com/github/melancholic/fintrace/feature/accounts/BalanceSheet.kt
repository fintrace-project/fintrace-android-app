package com.github.melancholic.fintrace.feature.accounts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Booking
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.SharedButtons
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatMoneyInText
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.feature.accounts.resources.Res
import com.github.melancholic.fintrace.feature.accounts.resources.account_not_saved
import com.github.melancholic.fintrace.feature.accounts.resources.balance_after_sync
import com.github.melancholic.fintrace.feature.accounts.resources.balance_book
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete_again
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete_text
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete_text_first
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete_text_gap
import com.github.melancholic.fintrace.feature.accounts.resources.balance_delete_title
import com.github.melancholic.fintrace.feature.accounts.resources.balance_keep
import com.github.melancholic.fintrace.feature.accounts.resources.balance_only_newest
import com.github.melancholic.fintrace.feature.accounts.resources.balance_opening
import com.github.melancholic.fintrace.feature.accounts.resources.balance_recorded_at
import com.github.melancholic.fintrace.feature.accounts.resources.balance_refused
import com.github.melancholic.fintrace.feature.accounts.resources.balance_said
import com.github.melancholic.fintrace.feature.accounts.resources.balance_said_same
import com.github.melancholic.fintrace.feature.accounts.resources.balance_stale
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BalanceSheet(
    opened: OpenBalance,
    today: LocalDate,
    failed: Boolean,
    onBook: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
    onRefused: () -> Unit,
) {
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        BalanceSheetContent(opened, today, failed, onBook, onDelete, onRefused = onRefused)
    }
}

// The balance, or the question before it is deleted. The text scrolls, the buttons stay in view.
@Composable
fun BalanceSheetContent(
    opened: OpenBalance,
    today: LocalDate,
    failed: Boolean,
    onBook: () -> Unit,
    onDelete: () -> Unit,
    startAsking: Boolean = false,
    onRefused: () -> Unit = {},
) {
    var asking by rememberSaveable { mutableStateOf(startAsking) }
    // Its own surface, so that it reads the same outside the sheet, in a preview.
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 12.dp)) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (asking) Question(opened, today) else Figures(opened, today, onRefused)
            }
            if (failed) {
                Text(
                    stringResource(Res.string.account_not_saved),
                    Modifier.padding(top = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            SharedButtons(Modifier.padding(top = 12.dp)) { share ->
                if (asking) {
                    Button(
                        { asking = false },
                        share(1f),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface),
                    ) {
                        Text(stringResource(Res.string.balance_keep))
                    }
                    Button(
                        onDelete,
                        share(1f),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
                    ) {
                        Text(stringResource(Res.string.balance_delete))
                    }
                } else {
                    Actions(opened, share, onBook, onDelete = { asking = true })
                }
            }
        }
    }
}

@Composable
private fun Figures(
    opened: OpenBalance,
    today: LocalDate,
    onRefused: () -> Unit,
) {
    val balance = opened.balance
    val at = balance.at.local
    Soft(stringResource(Res.string.balance_recorded_at, formatDate(at.date, today), formatTime(at)))
    Text(
        money(balance.value, opened),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.displayLarge,
    )
    val difference = balance.difference
    Text(
        when {
            difference != null && difference == Amount(0) -> stringResource(Res.string.balance_said_same)

            difference != null -> stringResource(
                Res.string.balance_said,
                money(checkNotNull(opened.said), opened),
                money(difference.magnitude(), opened),
            )

            opened.opening -> stringResource(Res.string.balance_opening)

            else -> stringResource(Res.string.balance_after_sync)
        },
    )
    if (opened.booking == Booking.Stale) Soft(stringResource(Res.string.balance_stale))
    if (opened.booking == Booking.Refused) {
        TextButton(onRefused, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(0.dp)) {
            Text(stringResource(Res.string.balance_refused), style = MaterialTheme.typography.bodySmall)
        }
    }
    if (!opened.newest) Soft(stringResource(Res.string.balance_only_newest))
}

@Composable
private fun Question(opened: OpenBalance, today: LocalDate) {
    val balance = opened.balance
    val value = money(balance.value, opened)
    val day = formatDate(balance.at.day, today)
    val previous = opened.previous?.let { formatDate(it.at.day, today) }
    val difference = balance.difference?.takeIf { it != Amount(0) && opened.booking != Booking.Stale }
    Text(
        stringResource(Res.string.balance_delete_title),
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        when {
            previous == null -> stringResource(Res.string.balance_delete_text_first, value, day)

            difference == null -> stringResource(Res.string.balance_delete_text, value, day, previous)

            else -> stringResource(
                Res.string.balance_delete_text_gap,
                value,
                day,
                previous,
                money(difference.magnitude(), opened),
            )
        },
    )
    Text(stringResource(Res.string.balance_delete_again))
}

@Composable
private fun Actions(
    opened: OpenBalance,
    share: (Float) -> Modifier,
    onBook: () -> Unit,
    onDelete: () -> Unit
) {
    if (opened.balance.deletable) {
        Button(
            onDelete,
            share(1f),
            shape = MaterialTheme.shapes.medium,
            colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.error),
        ) {
            Icon(painterResource(FintraceIcons.trash), contentDescription = null, Modifier.padding(end = 6.dp).size(18.dp))
            Text(stringResource(Res.string.balance_delete))
        }
    }
    (opened.booking as? Booking.Open)?.let {
        ActionButton(stringResource(Res.string.balance_book, money(it.amount, opened)), onBook, share(1.4f))
    }
}

@Composable
private fun Soft(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}

private fun Amount.magnitude() = Amount(abs(tenThousandths))

@Composable
private fun money(amount: Amount, opened: OpenBalance) = formatMoneyInText(Money(amount, opened.balance.account.currency))
