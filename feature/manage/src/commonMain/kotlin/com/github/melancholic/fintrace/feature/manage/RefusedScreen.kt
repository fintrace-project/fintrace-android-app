package com.github.melancholic.fintrace.feature.manage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.RefusalReason.Thing
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import com.github.melancholic.fintrace.core.domain.WriteId
import com.github.melancholic.fintrace.core.ui.AccountBadge
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.EntityIcon
import com.github.melancholic.fintrace.core.ui.FigureRow
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.MoneyText
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.core.ui.PlainIcon
import com.github.melancholic.fintrace.core.ui.SharedButtons
import com.github.melancholic.fintrace.core.ui.englishPluralStringResource
import com.github.melancholic.fintrace.core.ui.formatMoneyInText
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.core.ui.refusalText
import com.github.melancholic.fintrace.core.ui.sendAgainText
import com.github.melancholic.fintrace.core.ui.shortDay
import com.github.melancholic.fintrace.feature.manage.resources.Res
import com.github.melancholic.fintrace.feature.manage.resources.categories_not_saved
import com.github.melancholic.fintrace.feature.manage.resources.category_archive_cancel
import com.github.melancholic.fintrace.feature.manage.resources.category_last_two
import com.github.melancholic.fintrace.feature.manage.resources.refused_archive
import com.github.melancholic.fintrace.feature.manage.resources.refused_archive_account
import com.github.melancholic.fintrace.feature.manage.resources.refused_archive_category
import com.github.melancholic.fintrace.feature.manage.resources.refused_balance
import com.github.melancholic.fintrace.feature.manage.resources.refused_balance_unknown
import com.github.melancholic.fintrace.feature.manage.resources.refused_button
import com.github.melancholic.fintrace.feature.manage.resources.refused_change
import com.github.melancholic.fintrace.feature.manage.resources.refused_change_account
import com.github.melancholic.fintrace.feature.manage.resources.refused_change_category
import com.github.melancholic.fintrace.feature.manage.resources.refused_change_entry
import com.github.melancholic.fintrace.feature.manage.resources.refused_change_transfer
import com.github.melancholic.fintrace.feature.manage.resources.refused_delete
import com.github.melancholic.fintrace.feature.manage.resources.refused_delete_balance
import com.github.melancholic.fintrace.feature.manage.resources.refused_delete_balance_unknown
import com.github.melancholic.fintrace.feature.manage.resources.refused_delete_entry
import com.github.melancholic.fintrace.feature.manage.resources.refused_delete_transfer
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_all
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_changes
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_count
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_expenses
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_named
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_one
import com.github.melancholic.fintrace.feature.manage.resources.refused_discard_title
import com.github.melancholic.fintrace.feature.manage.resources.refused_edit
import com.github.melancholic.fintrace.feature.manage.resources.refused_empty_text
import com.github.melancholic.fintrace.feature.manage.resources.refused_empty_title
import com.github.melancholic.fintrace.feature.manage.resources.refused_gone
import com.github.melancholic.fintrace.feature.manage.resources.refused_lead
import com.github.melancholic.fintrace.feature.manage.resources.refused_loading
import com.github.melancholic.fintrace.feature.manage.resources.refused_new_account
import com.github.melancholic.fintrace.feature.manage.resources.refused_new_category
import com.github.melancholic.fintrace.feature.manage.resources.refused_new_entry
import com.github.melancholic.fintrace.feature.manage.resources.refused_new_transfer
import com.github.melancholic.fintrace.feature.manage.resources.refused_read_only
import com.github.melancholic.fintrace.feature.manage.resources.refused_restore
import com.github.melancholic.fintrace.feature.manage.resources.refused_restore_account
import com.github.melancholic.fintrace.feature.manage.resources.refused_restore_category
import com.github.melancholic.fintrace.feature.manage.resources.refused_title
import com.github.melancholic.fintrace.feature.manage.resources.refused_waits
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

// What the list leads to; [switching] as [RefusedViewModel.edit] has it.
class RefusedActions(
    val back: () -> Unit,
    val edit: (RefusedEdit) -> Unit,
    val switching: (WorkspaceId, RefusedEdit?) -> Unit,
)

@Composable
fun RefusedScreen(actions: RefusedActions) {
    val model = koinViewModel<RefusedViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    RefusedContent(
        state,
        back = actions.back,
        onEdit = { card -> card.edit?.let { model.edit(it, card.workspace, actions.edit, actions.switching) } },
        onResend = model::resend,
        onDiscard = model::discard,
    )
}

@Composable
fun RefusedContent(
    state: RefusedState,
    back: () -> Unit,
    onEdit: (RefusedCard) -> Unit,
    onResend: (WriteId) -> Unit,
    onDiscard: (WriteId) -> Unit,
) {
    var discarding by rememberSaveable { mutableStateOf<Long?>(null) }
    PageScaffold(stringResource(Res.string.refused_title), onBack = back) { insets ->
        val page = Modifier.padding(insets)
        when (state) {
            RefusedState.Loading -> LoadingState(stringResource(Res.string.refused_loading), page)

            RefusedState.Empty -> EmptyState(
                FintraceIcons.check,
                stringResource(Res.string.refused_empty_title),
                page,
                stringResource(Res.string.refused_empty_text),
            )

            is RefusedState.Listed -> LazyColumn(
                Modifier.fillMaxSize().padding(insets),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item("lead") { Soft(stringResource(Res.string.refused_lead), Modifier.padding(horizontal = 4.dp)) }
                if (state.failed) {
                    item("failed") {
                        Text(
                            stringResource(Res.string.categories_not_saved),
                            Modifier.padding(horizontal = 4.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                state.groups.forEach { group ->
                    item("workspace-${group.workspace.value}") {
                        Text(
                            group.name,
                            Modifier.padding(horizontal = 4.dp).semantics { heading() },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    items(group.cards, key = { it.id.seq }) { card ->
                        Card(
                            card,
                            state.today,
                            onEdit = { onEdit(card) },
                            onResend = { onResend(card.id) },
                            onDiscard = { discarding = card.id.seq },
                        )
                    }
                }
            }
        }
    }
    val card = (state as? RefusedState.Listed)?.cards?.find { it.id.seq == discarding }
    if (card != null) {
        DiscardSheet(
            card,
            onConfirm = {
                discarding = null
                onDiscard(card.id)
            },
            onDismiss = { discarding = null },
        )
    }
}

@Composable
private fun Card(
    card: RefusedCard,
    today: LocalDate,
    onEdit: () -> Unit,
    onResend: () -> Unit,
    onDiscard: () -> Unit,
) {
    val title = title(card.title)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge) {
        // The buttons reach further out than the text, so that their words line up with it.
        Column(Modifier.padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp)) {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val day = "${shortDay(card.at.date, today)}, ${formatTime(card.at)}"
                FigureRow(
                    icon = { Picture(card.title.picture) },
                    text = {
                        Column {
                            Text(title, style = MaterialTheme.typography.labelLarge)
                            Soft(listOfNotNull(day, card.account).joinToString(" · "))
                        }
                    },
                    figure = { Figures(card.figures) },
                    modifier = Modifier.semantics(mergeDescendants = true) {},
                )
                Text(refusalText(card.reason))
                when (card.blocked) {
                    Blocked.GONE -> Soft(stringResource(Res.string.refused_gone, card.workspaceName))
                    Blocked.READ_ONLY -> Soft(stringResource(Res.string.refused_read_only, card.workspaceName))
                    null -> Unit
                }
                card.waiting.forEach { waiting ->
                    HorizontalDivider()
                    FigureRow(
                        icon = { Picture(waiting.title.picture) },
                        text = {
                            Column {
                                Text(title(waiting.title), style = MaterialTheme.typography.labelLarge)
                                Soft(stringResource(Res.string.refused_waits, waiting.waitsFor))
                            }
                        },
                        figure = { Figures(waiting.figures) },
                        modifier = Modifier.semantics(mergeDescendants = true) {},
                    )
                }
            }
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val colour = MaterialTheme.colorScheme.primary
                if (card.edit != null) Action(stringResource(Res.string.refused_edit), title, colour, onEdit)
                if (card.resend) Action(sendAgainText(), title, colour, onResend)
                Action(
                    stringResource(Res.string.refused_discard),
                    title,
                    MaterialTheme.colorScheme.error,
                    onDiscard,
                    Modifier.weight(1f).wrapContentWidth(Alignment.End),
                )
            }
        }
    }
}

// Every card has the same words, so a screen reader is told whose each one is.
@Composable
private fun Action(
    text: String,
    of: String,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spoken = stringResource(Res.string.refused_button, text, of)
    TextButton(
        onClick,
        modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics { contentDescription = spoken },
        contentPadding = PaddingValues(horizontal = 12.dp),
    ) {
        // As wide as the button leaves it, so that a short word is not centred away from the edge.
        Text(text, Modifier.widthIn(min = 24.dp), color = color, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Picture(picture: RefusedPicture) {
    when (picture) {
        is RefusedPicture.Category -> Box {
            EntityIcon(picture.id, picture.name, picture.icon)
            picture.account?.let {
                AccountBadge(it.id, it.name, it.icon, MaterialTheme.colorScheme.surface, Modifier.align(Alignment.BottomEnd))
            }
        }

        is RefusedPicture.Entity -> EntityIcon(picture.id, picture.name, picture.icon)

        RefusedPicture.Balance -> PlainIcon(FintraceIcons.pen)

        RefusedPicture.Transfer -> PlainIcon(FintraceIcons.arrowRightLeft)

        RefusedPicture.Unknown -> PlainIcon(FintraceIcons.circleQuestionMark)
    }
}

@Composable
private fun Figures(figures: List<RefusedFigure>) {
    Column(horizontalAlignment = Alignment.End) {
        figures.forEach { MoneyText(it.money, sign = it.sign, style = MaterialTheme.typography.titleSmall) }
    }
}

@Composable
private fun title(title: RefusedTitle): String {
    val name = title.name
    val (named, unnamed) = when (title.action) {
        RefusedAction.NEW -> when (title.thing) {
            Thing.ENTRY -> return name ?: stringResource(Res.string.refused_new_entry)
            Thing.TRANSFER -> return name ?: stringResource(Res.string.refused_new_transfer)
            Thing.ACCOUNT -> return stringResource(Res.string.refused_new_account, name.orEmpty())
            Thing.CATEGORY -> return stringResource(Res.string.refused_new_category, name.orEmpty())
            Thing.BALANCE -> Res.string.refused_balance to Res.string.refused_balance_unknown
        }

        RefusedAction.CHANGE -> Res.string.refused_change to when (title.thing) {
            Thing.TRANSFER -> Res.string.refused_change_transfer
            Thing.ACCOUNT -> Res.string.refused_change_account
            Thing.CATEGORY -> Res.string.refused_change_category
            else -> Res.string.refused_change_entry
        }

        RefusedAction.DELETE -> if (title.thing == Thing.BALANCE) {
            Res.string.refused_delete_balance to Res.string.refused_delete_balance_unknown
        } else {
            Res.string.refused_delete to if (title.thing == Thing.TRANSFER) {
                Res.string.refused_delete_transfer
            } else {
                Res.string.refused_delete_entry
            }
        }

        RefusedAction.ARCHIVE -> Res.string.refused_archive to if (title.thing == Thing.ACCOUNT) {
            Res.string.refused_archive_account
        } else {
            Res.string.refused_archive_category
        }

        RefusedAction.RESTORE -> Res.string.refused_restore to if (title.thing == Thing.ACCOUNT) {
            Res.string.refused_restore_account
        } else {
            Res.string.refused_restore_category
        }
    }
    return if (name == null) stringResource(unnamed) else stringResource(named, name)
}

// Asked once: this is the only copy.
@Composable
private fun DiscardSheet(
    card: RefusedCard,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) = Sheet(
    onDismiss,
    buttons = {
        SharedButtons(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp)) { share ->
            Button(
                onDismiss,
                share(1f),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface),
            ) {
                Text(stringResource(Res.string.category_archive_cancel))
            }
            Button(
                onConfirm,
                share(1f),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError),
            ) {
                Text(stringResource(Res.string.refused_discard))
            }
        }
    },
) {
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val title = title(card.title)
        // A new account or category is asked about by its name, anything else is named under the question.
        val named = card.title.name?.takeIf {
            card.title.action == RefusedAction.NEW && (card.title.thing == Thing.ACCOUNT || card.title.thing == Thing.CATEGORY)
        }
        Text(
            if (named == null) {
                stringResource(Res.string.refused_discard_title)
            } else {
                stringResource(Res.string.refused_discard_named, named)
            },
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
        )
        if (named == null) {
            val figures = card.figures.map { formatMoneyInText(it.money, it.sign) }
            Text((listOf(title) + figures).joinToString(", "), style = MaterialTheme.typography.labelLarge)
        }
        if (card.waitingCount > 0) Text(discardedWith(card))
        Text(stringResource(if (card.waitingCount > 0) Res.string.refused_discard_all else Res.string.refused_discard_one))
    }
}

// Each by its figure where they are few and all listed, a count otherwise.
@Composable
private fun discardedWith(card: RefusedCard): String {
    val waiting = card.waiting
    val count = card.waitingCount
    if (waiting.size != count || count > FEW) return englishPluralStringResource(Res.plurals.refused_discard_count, count, count)
    val items = waiting.map { one ->
        if (one.figures.isEmpty()) title(one.title) else one.figures.map { formatMoneyInText(it.money, it.sign) }.joinToString(" → ")
    }
    val joined = if (items.size == 1) {
        items.single()
    } else {
        stringResource(Res.string.category_last_two, items.dropLast(1).joinToString(", "), items.last())
    }
    val text = if (waiting.all { it.expense }) Res.plurals.refused_discard_expenses else Res.plurals.refused_discard_changes
    return englishPluralStringResource(text, count, count, joined)
}

private const val FEW = 3

@Composable
private fun Soft(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
