package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// One of a few, side by side. Material's own fill for the chosen one is too pale to be seen on a card's colour.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SegmentedChoice(
    names: List<String>,
    chosen: Int,
    onChoose: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = SegmentedButtonDefaults.colors(
        activeContainerColor = MaterialTheme.colorScheme.primary,
        activeContentColor = MaterialTheme.colorScheme.onPrimary,
    )
    SingleChoiceSegmentedButtonRow(modifier.height(IntrinsicSize.Min)) {
        names.forEachIndexed { index, name ->
            SegmentedButton(
                selected = index == chosen,
                onClick = { onChoose(index) },
                shape = SegmentedButtonDefaults.itemShape(index, names.size),
                colors = colors,
                modifier = Modifier.heightIn(min = 48.dp).fillMaxHeight(),
                icon = {},
                label = { Text(name) },
            )
        }
    }
}
