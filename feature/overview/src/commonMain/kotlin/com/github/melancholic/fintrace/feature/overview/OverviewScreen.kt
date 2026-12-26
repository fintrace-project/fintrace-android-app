package com.github.melancholic.fintrace.feature.overview

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.feature.overview.resources.Res
import com.github.melancholic.fintrace.feature.overview.resources.overview_tagline
import com.github.melancholic.fintrace.feature.overview.resources.overview_title
import org.jetbrains.compose.resources.stringResource

@Composable
fun OverviewScreen() {
    Scaffold { insets ->
        Column(
            modifier = Modifier.fillMaxSize().padding(insets).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(Res.string.overview_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(Res.string.overview_tagline), style = MaterialTheme.typography.bodyLarge)
        }
    }
}
