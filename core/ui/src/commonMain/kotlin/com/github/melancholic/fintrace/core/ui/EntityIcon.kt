package com.github.melancholic.fintrace.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.melancholic.fintrace.core.ui.resources.Res
import com.github.melancholic.fintrace.core.ui.resources.banknote
import com.github.melancholic.fintrace.core.ui.resources.briefcase
import com.github.melancholic.fintrace.core.ui.resources.bus
import com.github.melancholic.fintrace.core.ui.resources.circle_arrow_down
import com.github.melancholic.fintrace.core.ui.resources.circle_arrow_up
import com.github.melancholic.fintrace.core.ui.resources.credit_card
import com.github.melancholic.fintrace.core.ui.resources.landmark
import com.github.melancholic.fintrace.core.ui.resources.piggy_bank
import com.github.melancholic.fintrace.core.ui.resources.shapes
import com.github.melancholic.fintrace.core.ui.resources.shopping_cart
import com.github.melancholic.fintrace.core.ui.resources.utensils
import com.github.melancholic.fintrace.core.ui.resources.wallet
import org.jetbrains.compose.resources.painterResource

// Core's icon names (design record §4.7) and the picture for each; a name without one shows the initials.
private val PICTURES = mapOf(
    "icon.general.income" to Res.drawable.circle_arrow_down,
    "icon.general.expense" to Res.drawable.circle_arrow_up,
    "icon.general.others" to Res.drawable.shapes,
    "icon.finance.card" to Res.drawable.credit_card,
    "icon.finance.account" to Res.drawable.landmark,
    "icon.finance.cash" to Res.drawable.banknote,
    "icon.finance.wallet" to Res.drawable.wallet,
    "icon.finance.savings" to Res.drawable.piggy_bank,
    "icon.work.salary" to Res.drawable.briefcase,
    "icon.food.groceries" to Res.drawable.shopping_cart,
    "icon.food.restaurant" to Res.drawable.utensils,
    "icon.transport.public-transport" to Res.drawable.bus,
)

// The name beside it says the same, so a screen reader skips it.
@Composable
fun EntityIcon(
    id: String,
    name: String,
    icon: String?,
    modifier: Modifier = Modifier,
    size: Dp = 40.dp,
) {
    val accent = accentOf(id)
    val tone = if (FintraceTheme.colors.dark) accent.dark else accent.light
    Box(
        modifier.size(size).background(tone.tint, MaterialTheme.shapes.small).clearAndSetSemantics {},
        contentAlignment = Alignment.Center,
    ) {
        val picture = PICTURES[icon]
        if (picture != null) {
            Icon(painterResource(picture), contentDescription = null, Modifier.fillMaxSize(0.55f), tint = tone.strong)
        } else {
            // In the box's measure, not the phone's text size: the box does not grow.
            val letters = with(LocalDensity.current) { (size * 0.36f).toSp() }
            Text(
                initials(name),
                color = tone.strong,
                fontSize = letters,
                lineHeight = letters,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
