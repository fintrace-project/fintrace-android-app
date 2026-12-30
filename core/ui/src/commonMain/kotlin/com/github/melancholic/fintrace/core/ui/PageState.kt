package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

// A page with nothing to list: what it is, why, and what can be done about it.
@Composable
fun EmptyState(
    icon: DrawableResource,
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
    actions: @Composable ColumnScope.() -> Unit = {},
) = CentredPage(modifier) {
    Box(
        Modifier.size(64.dp).background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.extraLarge),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
    }
    Words(title, text)
    actions()
}

@Composable
fun LoadingState(
    title: String,
    modifier: Modifier = Modifier,
    text: String? = null,
) = CentredPage(modifier) {
    CircularProgressIndicator(trackColor = MaterialTheme.colorScheme.surface)
    Words(title, text)
}

// The main action of a page is filled with the accent, any other sits on a card's colour.
@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    main: Boolean = true,
    enabled: Boolean = true,
) {
    val colors = if (main) {
        ButtonDefaults.buttonColors()
    } else {
        ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
    }
    Button(onClick, modifier.heightIn(min = 48.dp), enabled = enabled, shape = MaterialTheme.shapes.medium, colors = colors) {
        Text(text, textAlign = TextAlign.Center)
    }
}

// In the middle of the page, and scrolled where large text makes it taller than the page. Inside a column that
// scrolls already it takes its own height.
@Composable
private fun CentredPage(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val scrolling = if (constraints.hasBoundedHeight) {
            Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight)
        } else {
            Modifier
        }
        Column(
            Modifier.fillMaxWidth().then(scrolling).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = content,
            )
        }
    }
}

@Composable
private fun Words(title: String, text: String?) {
    Text(
        title,
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.titleLarge,
        textAlign = TextAlign.Center,
    )
    if (text != null) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}
