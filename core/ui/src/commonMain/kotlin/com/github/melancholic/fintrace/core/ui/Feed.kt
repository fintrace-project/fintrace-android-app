package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.domain.AccountId
import com.github.melancholic.fintrace.core.domain.AccountRef
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.domain.Operation
import com.github.melancholic.fintrace.core.domain.RecordedBalance
import com.github.melancholic.fintrace.core.domain.Transfer
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.feed_balance
import com.github.melancholic.fintrace.core.ui.resources.feed_book
import com.github.melancholic.fintrace.core.ui.resources.feed_gap
import com.github.melancholic.fintrace.core.ui.resources.feed_pending
import com.github.melancholic.fintrace.core.ui.resources.feed_planned
import com.github.melancholic.fintrace.core.ui.resources.feed_planned_closed
import com.github.melancholic.fintrace.core.ui.resources.feed_planned_count
import com.github.melancholic.fintrace.core.ui.resources.feed_planned_next
import com.github.melancholic.fintrace.core.ui.resources.feed_planned_open
import com.github.melancholic.fintrace.core.ui.resources.feed_rate
import com.github.melancholic.fintrace.core.ui.resources.feed_spent
import com.github.melancholic.fintrace.core.ui.resources.feed_transfer
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

// Its day is after today; a recorded balance never is.
val FeedItem.planned: Boolean
    get() = when (this) {
        is Operation -> planned
        is Transfer -> planned
        is RecordedBalance -> false
    }

// The card of one day.
@Composable
fun DayPanel(
    date: LocalDate,
    today: LocalDate,
    modifier: Modifier = Modifier,
    spent: List<Money> = emptyList(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier.fillMaxWidth(), shape = DAY_SHAPE) {
        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                // A planned day has nothing spent: its mark stays by the date.
                horizontalArrangement = if (spent.isEmpty()) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    dayHeading(date, today),
                    Modifier.semantics { heading() },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
                if (date > today) {
                    Text(
                        stringResource(Res.string.feed_planned),
                        Modifier.border(1.dp, MaterialTheme.colorScheme.outline, CircleShape).padding(horizontal = 8.dp, vertical = 1.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (spent.isNotEmpty()) Spent(spent)
            }
            content()
        }
    }
}

// One figure, or a few where a rate is missing. Quiet: the entries under it have the colour.
@Composable
private fun Spent(spent: List<Money>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        spent.forEach { money ->
            val spoken = stringResource(Res.string.feed_spent, formatMoney(money))
            MoneyText(
                money,
                Modifier.semantics { contentDescription = spoken },
                sign = MoneySign.MINUS,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * One entry of a feed. [own] is the account whose feed it is: its name is left out and a transfer is read from its side.
 * [dated] puts the day into the row, where no day heading says it.
 */
@Composable
fun FeedRow(
    item: FeedItem,
    today: LocalDate,
    modifier: Modifier = Modifier,
    own: AccountId? = null,
    dated: Boolean = false,
    onOpen: (() -> Unit)? = null,
    onBook: (() -> Unit)? = null,
    bookable: Boolean = onBook != null,
) {
    val day = if (dated) shortDay(item.at.day, today) else null
    when (item) {
        is Operation -> OperationRow(item, day, own, modifier, onOpen)
        is Transfer -> TransferRow(item, day, own, modifier, onOpen)
        is RecordedBalance -> BalanceRow(item, modifier, onOpen, onBook, bookable)
    }
}

// Every planned entry in one line, to be opened by a tap.
@Composable
fun PlannedLine(
    count: Int,
    next: LocalDate,
    today: LocalDate,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = stringResource(if (open) Res.string.feed_planned_open else Res.string.feed_planned_closed)
    val spoken = Modifier.semantics {
        role = Role.Button
        stateDescription = state
    }
    Surface(onToggle, modifier.fillMaxWidth().then(spoken), shape = DAY_SHAPE) {
        Row(
            Modifier.heightIn(min = 48.dp).padding(start = 16.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val soft = MaterialTheme.colorScheme.onSurfaceVariant
            Icon(painterResource(FintraceIcons.calendarClock), contentDescription = null, Modifier.size(18.dp), tint = soft)
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(englishPluralStringResource(Res.plurals.feed_planned_count, count, count), fontWeight = FontWeight.SemiBold)
                Text(stringResource(Res.string.feed_planned_next, formatDate(next, today)), color = soft)
            }
            Icon(
                painterResource(FintraceIcons.chevronDown),
                contentDescription = null,
                Modifier.size(18.dp).rotate(if (open) 180f else 0f),
                tint = soft,
            )
        }
    }
}

@Composable
private fun OperationRow(
    operation: Operation,
    day: String?,
    own: AccountId?,
    modifier: Modifier,
    onOpen: (() -> Unit)?,
) {
    val income = operation.kind == Kind.INCOME
    val entry = if (income) FintraceTheme.colors.income else FintraceTheme.colors.expense
    val fill = if (operation.planned) MaterialTheme.colorScheme.surface else entry.soft
    EntryCard(
        fill = fill,
        border = entry.border,
        onClick = onOpen,
        modifier = modifier,
        icon = {
            Box {
                EntityIcon(operation.category.id.value, operation.category.name, operation.category.icon)
                if (own == null) {
                    with(operation.account) { AccountBadge(id.value, name, icon, fill, Modifier.align(Alignment.BottomEnd)) }
                }
            }
        },
        title = { Title(operation.category.name) },
        details = listOfNotNull(operation.account.name.takeIf { own == null }, day, operation.comment),
        pending = operation.pending,
        figure = {
            Figure(operation.amount, operation.account.currency, if (income) MoneySign.PLUS else MoneySign.MINUS)
        },
    )
}

@Composable
private fun TransferRow(
    transfer: Transfer,
    day: String?,
    own: AccountId?,
    modifier: Modifier,
    onOpen: (() -> Unit)?,
) {
    val source = transfer.source
    val target = transfer.target
    val incoming = own == target.account.id
    val entry = when {
        own == null -> FintraceTheme.colors.transfer
        incoming -> FintraceTheme.colors.income
        else -> FintraceTheme.colors.expense
    }
    val same = source.account.currency == target.account.currency && source.amount == target.amount
    val rate = transfer.rate?.takeUnless { same }?.let { stringResource(Res.string.feed_rate, formatRate(it)) }
    // Says what the row is where nothing else would be under the names.
    val word = stringResource(Res.string.feed_transfer).takeIf { same && day == null && !transfer.pending }
    EntryCard(
        fill = if (transfer.planned) MaterialTheme.colorScheme.surface else entry.soft,
        border = entry.border,
        onClick = onOpen,
        modifier = modifier,
        icon = { PlainIcon(FintraceIcons.arrowRightLeft) },
        title = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Title(source.account.name)
                Title("→")
                Title(target.account.name)
            }
        },
        details = listOfNotNull(day, rate, transfer.comment, word.takeIf { transfer.comment == null }),
        pending = transfer.pending,
        figure = {
            Column(horizontalAlignment = Alignment.End) {
                if (own == null) {
                    Figure(source.amount, source.account.currency)
                    if (!same) Figure(target.amount, target.account.currency)
                } else {
                    val leg = if (incoming) target else source
                    Figure(leg.amount, leg.account.currency, if (incoming) MoneySign.PLUS else MoneySign.MINUS)
                }
            }
        },
    )
}

// A balance that was counted, and under it what the entries did not account for.
@Composable
private fun BalanceRow(
    balance: RecordedBalance,
    modifier: Modifier,
    onOpen: (() -> Unit)?,
    onBook: (() -> Unit)?,
    bookable: Boolean,
) {
    val difference = balance.difference?.takeIf { it != Amount(0) }
    val colors = FintraceTheme.colors
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        EntryCard(
            fill = colors.anchor.soft,
            border = colors.anchor.border,
            onClick = onOpen,
            icon = {
                Box {
                    PlainIcon(FintraceIcons.pen)
                    if (difference != null) Bang(Modifier.align(Alignment.TopEnd))
                }
            },
            title = { Title(stringResource(Res.string.feed_balance)) },
            details = emptyList(),
            pending = balance.pending,
            figure = { Figure(balance.value, balance.account.currency) },
        )
        if (difference != null) {
            EntryCard(
                fill = MaterialTheme.colorScheme.surface,
                border = colors.anchor.border,
                onClick = onBook,
                modifier = Modifier.dashed(MaterialTheme.colorScheme.outline),
                bordered = false,
                icon = { PlainIcon(FintraceIcons.circleQuestionMark) },
                title = { Title(stringResource(Res.string.feed_gap)) },
                details = if (bookable) listOf(stringResource(Res.string.feed_book)) else emptyList(),
                pending = false,
                figure = {
                    Figure(difference, balance.account.currency, if (difference > Amount(0)) MoneySign.PLUS else MoneySign.MINUS)
                },
            )
        }
    }
}

@Composable
private fun EntryCard(
    fill: Color,
    border: Color,
    onClick: (() -> Unit)?,
    icon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    details: List<String>,
    pending: Boolean,
    figure: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    bordered: Boolean = true,
) {
    val shape = MaterialTheme.shapes.extraSmall
    FigureRow(
        icon = icon,
        text = {
            Column {
                title()
                Details(details, pending)
            }
        },
        figure = figure,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(fill)
            .then(if (bordered) Modifier.border(1.dp, border, shape) else Modifier)
            .then(
                if (onClick ==
                    null
                ) {
                    Modifier.semantics(mergeDescendants = true) {}
                } else {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                }
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Details(details: List<String>, pending: Boolean) {
    if (details.isEmpty() && !pending) return
    val style = MaterialTheme.typography.labelMedium
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
        if (details.isNotEmpty()) {
            Text(
                details.joinToString(" · "),
                color = soft,
                style = style,
                fontWeight = FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (pending) {
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                val size = with(LocalDensity.current) { style.fontSize.toDp() }
                Icon(painterResource(FintraceIcons.clock), contentDescription = null, Modifier.size(size))
                Text(stringResource(Res.string.feed_pending), style = style)
            }
        }
    }
}

@Composable
private fun Figure(
    amount: Amount,
    currency: String,
    sign: MoneySign = MoneySign.OWN,
) {
    MoneyText(Money(amount, currency), sign = sign, style = MaterialTheme.typography.titleSmall)
}

// The account on the corner of its category's picture, ringed in the row's colour.
@Composable
fun AccountBadge(
    id: String,
    name: String,
    icon: String?,
    ring: Color,
    modifier: Modifier = Modifier
) {
    Box(modifier.offset(6.dp, 6.dp).background(ring, BADGE_SHAPE).padding(1.5.dp)) {
        EntityIcon(id, name, icon, size = 20.dp)
    }
}

// A picture for what has no colour of its own.
@Composable
fun PlainIcon(icon: DrawableResource) {
    Box(
        Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(20.dp))
    }
}

@Composable
private fun Bang(modifier: Modifier) {
    val size = 16.dp
    Box(
        modifier.offset(5.dp, (-5).dp).size(size).background(FintraceTheme.colors.onWarningSoft, CircleShape).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val text = with(LocalDensity.current) { 11.dp.toSp() }
        Text("!", color = FintraceTheme.colors.warningSoft, fontSize = text, lineHeight = text, fontWeight = FontWeight.ExtraBold)
    }
}

private fun Modifier.dashed(color: Color) = drawWithContent {
    drawContent()
    val width = 1.dp.toPx()
    drawRoundRect(
        color,
        topLeft = Offset(width / 2, width / 2),
        size = Size(size.width - width, size.height - width),
        cornerRadius = CornerRadius(7.dp.toPx()),
        style = Stroke(width, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
    )
}

private val DAY_SHAPE = RoundedCornerShape(15.dp)
private val BADGE_SHAPE = RoundedCornerShape(7.dp)
