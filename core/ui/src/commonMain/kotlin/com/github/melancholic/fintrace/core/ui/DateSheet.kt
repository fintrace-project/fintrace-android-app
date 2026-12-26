package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.date_now
import com.github.melancholic.fintrace.core.ui.resources.date_set_time
import com.github.melancholic.fintrace.core.ui.resources.date_time
import com.github.melancholic.fintrace.core.ui.resources.day_yesterday
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.minus
import org.jetbrains.compose.resources.stringResource

private const val DAY = 86_400_000L

/**
 * The calendar, opened at once, and the time behind its row.
 * [day] is null while the form is at "Now"; a day that is not [selectable] cannot be tapped.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateSheet(
    day: LocalDate?,
    today: LocalDate,
    time: LocalTime,
    timeText: String,
    hint: String,
    onNow: () -> Unit,
    onDay: (LocalDate) -> Unit,
    onTime: (LocalTime) -> Unit,
    onDismiss: () -> Unit,
    selectable: (LocalDate) -> Boolean = { true },
) {
    var typingTime by rememberSaveable { mutableStateOf(false) }
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (typingTime) {
                TimeStep(time, onTime)
            } else {
                val yesterday = today.minus(DatePeriod(days = 1))
                FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(day == null, onNow, { Text(stringResource(Res.string.date_now)) })
                    FilterChip(
                        day == yesterday,
                        { onDay(yesterday) },
                        { Text(stringResource(Res.string.day_yesterday)) },
                        enabled = selectable(yesterday),
                    )
                }
                Calendar(day, today, onDay, selectable)
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) { typingTime = true }
                        .heightIn(min = 48.dp).padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(Res.string.date_time))
                    Text(timeText, style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    hint,
                    Modifier.padding(horizontal = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Calendar(
    day: LocalDate?,
    today: LocalDate,
    onDay: (LocalDate) -> Unit,
    selectable: (LocalDate) -> Boolean,
) {
    val state = rememberDatePickerState(
        initialSelectedDateMillis = day?.millis,
        initialDisplayedMonthMillis = (day ?: today).millis,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = selectable(dayOf(utcTimeMillis))
        },
    )
    val picked by rememberUpdatedState(onDay)
    // The picker says nothing when the chosen day is tapped again: the setter does.
    val picking = remember(state) {
        object : DatePickerState by state {
            override var selectedDateMillis: Long?
                get() = state.selectedDateMillis
                set(value) {
                    state.selectedDateMillis = value
                    value?.let { picked(dayOf(it)) }
                }
        }
    }
    DatePicker(
        picking,
        title = null,
        headline = null,
        showModeToggle = false,
        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeStep(time: LocalTime, onTime: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(time.hour, time.minute)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(Res.string.date_time), style = MaterialTheme.typography.titleMedium)
        TimeInput(state)
        ActionButton(
            stringResource(Res.string.date_set_time),
            { onTime(LocalTime(state.hour, state.minute)) },
            Modifier.fillMaxWidth(),
        )
    }
}

private val LocalDate.millis get() = toEpochDays() * DAY

private fun dayOf(millis: Long) = LocalDate.fromEpochDays(millis.floorDiv(DAY))
