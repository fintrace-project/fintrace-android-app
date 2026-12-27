package com.github.melancholic.fintrace.feature.forms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.BalanceText
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.EntityTile
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.TileGrid
import com.github.melancholic.fintrace.feature.forms.resources.Res
import com.github.melancholic.fintrace.feature.forms.resources.entry_all
import com.github.melancholic.fintrace.feature.forms.resources.entry_category
import com.github.melancholic.fintrace.feature.forms.resources.entry_choose
import com.github.melancholic.fintrace.feature.forms.resources.entry_in
import com.github.melancholic.fintrace.feature.forms.resources.entry_search
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// The categories used last as tiles, and the way to all of them.
@Composable
internal fun Categories(
    tiles: List<Category>,
    chosen: CategoryId?,
    onChoose: (CategoryId) -> Unit,
    onAll: () -> Unit
) {
    val all = stringResource(Res.string.entry_all)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        TileGrid(tiles + null, Modifier.padding(6.dp)) { category ->
            if (category == null) {
                EntityTile(
                    all,
                    picture = {
                        Box(
                            Modifier.size(48.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(painterResource(FintraceIcons.ellipsis), contentDescription = null, Modifier.size(22.dp))
                        }
                    },
                    onClick = onAll,
                )
            } else {
                CategoryTile(category, chosen, onClick = { onChoose(category.id) })
            }
        }
    }
}

@Composable
private fun CategoryTile(
    category: Category,
    chosen: CategoryId?,
    onClick: () -> Unit,
    inside: Int = 0,
) {
    EntityTile(
        category.name,
        picture = {
            Box {
                EntityIcon(category.id.value, category.name, category.icon, size = 48.dp)
                if (inside > 0) Count(inside, Modifier.align(Alignment.TopEnd))
            }
        },
        onClick = onClick,
        chosen = category.id == chosen,
    )
}

@Composable
private fun Count(count: Int, modifier: Modifier) {
    Box(
        modifier.offset(6.dp, (-4).dp).background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(horizontal = 5.dp),
    ) {
        Text(count.toString(), style = MaterialTheme.typography.labelSmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerSheet(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            Text(
                title,
                Modifier.padding(horizontal = 20.dp, vertical = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            content()
        }
    }
}

// Rows rather than tiles: a balance needs the width.
@Composable
internal fun AccountSheet(
    title: String,
    accounts: List<Account>,
    chosen: AccountId?,
    onChoose: (AccountId) -> Unit,
    onDismiss: () -> Unit,
) = PickerSheet(title, onDismiss) {
    accounts.forEach { account ->
        Surface({ onChoose(account.id) }, Modifier.fillMaxWidth().semantics { selected = account.id == chosen }) {
            Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                FigureRow(
                    icon = { EntityIcon(account.id.value, account.name, account.icon) },
                    text = { Text(account.name, style = MaterialTheme.typography.labelLarge) },
                    figure = { BalanceText(account.balance, account.currency, alignment = Alignment.End) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
                Box(Modifier.padding(start = 8.dp).size(20.dp)) {
                    if (account.id == chosen) {
                        Icon(
                            painterResource(FintraceIcons.check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * All categories of a kind, level by level: one with others inside opens them, one without is picked at once.
 * A search looks at every level.
 */
@Composable
internal fun CategorySheet(
    categories: CategoryTree,
    kind: Kind,
    chosen: CategoryId?,
    onChoose: (CategoryId) -> Unit,
    onDismiss: () -> Unit,
) = PickerSheet(stringResource(Res.string.entry_category), onDismiss) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    val search = rememberTextFieldState()
    val label = stringResource(Res.string.entry_search)
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(FintraceIcons.search), contentDescription = null, Modifier.size(18.dp), tint = soft)
            BasicTextField(
                search,
                Modifier.weight(1f).semantics { contentDescription = label },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                lineLimits = TextFieldLineLimits.SingleLine,
                decorator = { inner ->
                    if (search.text.isEmpty()) Text(label, Modifier.clearAndSetSemantics {}, color = soft)
                    inner()
                },
            )
        }
    }

    val sought = search.text.toString().trim()

    // What a search finds is picked: opening it would happen behind the results.
    @Composable
    fun grid(of: List<Category>) = TileGrid(of, Modifier.padding(horizontal = 12.dp)) { category ->
        val inside = categories.children(category.id).size
        CategoryTile(
            category,
            chosen,
            inside = inside,
            onClick = { if (inside > 0 && sought.isEmpty()) opened = category.id.value else onChoose(category.id) },
        )
    }

    if (sought.isNotEmpty()) {
        grid(
            categories.all.filter {
                it.kind == kind && !it.archived && it.parentId != null && it.name.contains(sought, ignoreCase = true)
            }.sortedBy { it.name },
        )
    } else {
        val top = categories.children(categories.root(kind).id)
        grid(top)
        // The opened one and those above it, below the top level.
        val open = opened?.let { categories[CategoryId(it)] }?.takeIf { it.kind == kind }
        open?.let { categories.path(it.id) }.orEmpty().forEach { level ->
            HorizontalDivider(Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Text(
                stringResource(Res.string.entry_in, level.name),
                Modifier.padding(horizontal = 20.dp),
                color = soft,
                style = MaterialTheme.typography.bodySmall,
            )
            grid(categories.children(level.id))
        }
        open?.let {
            ActionButton(
                stringResource(Res.string.entry_choose, it.name),
                { onChoose(it.id) },
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}
