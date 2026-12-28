package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.currencies
import com.github.melancholic.fintrace.core.ui.resources.currency
import com.github.melancholic.fintrace.core.ui.resources.currency_all
import com.github.melancholic.fintrace.core.ui.resources.currency_none
import com.github.melancholic.fintrace.core.ui.resources.currency_search
import com.github.melancholic.fintrace.core.ui.resources.currency_used
import com.github.melancholic.fintrace.core.ui.resources.currency_value
import com.github.melancholic.fintrace.core.ui.resources.on_it
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource

// A form's currency: its code and name, and the way to the list, if it can be changed.
@Composable
fun CurrencyRowField(code: String, onClick: (() -> Unit)? = null) {
    val name = currencyNames(stringArrayResource(Res.array.currencies)).find { it.code == code }?.name ?: code
    OptionRow(stringResource(Res.string.currency), stringResource(Res.string.currency_value, code, name), onClick)
}

// What an account holds now, as typed.
@Composable
fun OnItField(
    value: String,
    onValue: (String) -> Unit,
    currency: String,
) {
    val label = stringResource(Res.string.on_it)
    Text(
        label,
        Modifier.padding(start = 4.dp, top = 4.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontWeight = FontWeight.SemiBold,
        style = MaterialTheme.typography.bodySmall,
    )
    AmountField(value, onValue, currency = currency, label = label, signed = true)
}

// [used] are listed first.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CurrencySheet(
    used: List<String>,
    chosen: String,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
) = ModalBottomSheet(
    onDismiss,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = MaterialTheme.colorScheme.surface,
) {
    CurrencyList(currencyNames(stringArrayResource(Res.array.currencies)), used, chosen, onChoose)
}

@Composable
internal fun CurrencyList(
    all: List<CurrencyName>,
    used: List<String>,
    chosen: String,
    onChoose: (String) -> Unit,
) {
    val search = rememberTextFieldState()
    val query = search.text.toString()
    val (here, others) = currencyChoices(all, used)
    fun List<CurrencyName>.found() = filter { it.matches(query, currencySymbol(it.code)) }
    val foundHere = here.found()
    val foundOthers = others.found()
    Column(Modifier.fillMaxWidth()) {
        Text(
            stringResource(Res.string.currency),
            Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        val label = stringResource(Res.string.currency_search)
        SearchField(search, label, label, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
            listOf(Res.string.currency_used to foundHere, Res.string.currency_all to foundOthers)
                .filter { it.second.isNotEmpty() }
                .forEach { (title, list) ->
                    item {
                        Text(
                            stringResource(title),
                            Modifier.padding(horizontal = 20.dp, vertical = 6.dp).semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    items(list.size, key = { list[it].code }) { index ->
                        HorizontalDivider()
                        CurrencyRow(list[index], list[index].code == chosen) { onChoose(list[index].code) }
                    }
                }
            if (foundHere.isEmpty() && foundOthers.isEmpty()) {
                item {
                    Text(stringResource(Res.string.currency_none), Modifier.padding(20.dp))
                }
            }
        }
    }
}

@Composable
private fun CurrencyRow(
    currency: CurrencyName,
    chosen: Boolean,
    onClick: () -> Unit,
) = ChoiceRow(chosen, onClick) {
    Text(currency.code, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
    Text(currency.name, Modifier.weight(1f))
}
