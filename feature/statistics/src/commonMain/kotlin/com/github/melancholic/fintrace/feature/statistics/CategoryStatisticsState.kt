package com.github.melancholic.fintrace.feature.statistics

import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTotals
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Ratio
import com.github.melancholic.fintrace.core.domain.Stopped

// The category whose level is shown.
data class OpenCategory(
    val id: CategoryId,
    val name: String,
    val parentId: CategoryId?, // null right under the branch's root
    val parentName: String?,
)

data class LevelRow(
    val line: ExpenseRow,
    val opens: Boolean,
    val own: Boolean, // the level category's own operations, beside its subcategories
)

data class LevelFigures(
    val currency: String,
    val total: Amount?,
    val ratio: Ratio?, // of the level above; null at the top
    val rows: List<LevelRow>, // those of categories the phone knows
    val empty: Boolean = rows.isEmpty(), // Core gave none: nothing here in this period, and `total` says nothing
)

data class CategoryStatisticsState(
    val pick: StatisticsPick,
    val kind: Kind,
    val level: OpenCategory?, // null: the top of the branch
    val figures: LevelFigures?, // null: no answer
    val withoutRate: List<String> = emptyList(),
    val age: Age? = null,
    val withoutPending: Boolean = false,
    val refreshing: Boolean = false,
    val stopped: Stopped? = null, // as StatisticsState's
    val instead: Instead? = null,
) {
    // As StatisticsState's: something was spent or earned, and none of it has a rate.
    val noRate: List<String>?
        get() = pick.accountCurrencies.takeIf { figures != null && !figures.empty && figures.total == null }
}

// Null for the top, and for a category the tree no longer has.
fun openCategory(id: CategoryId?, tree: CategoryTree): OpenCategory? {
    val category = id?.let { tree[it] } ?: return null
    val parent = category.parentId?.let { tree[it] }?.takeIf { it.parentId != null }
    return OpenCategory(category.id, category.name, parent?.id, parent?.name)
}

fun levelFigures(
    totals: CategoryTotals,
    tree: CategoryTree,
    level: CategoryId?
): LevelFigures {
    val at = totals.rows.firstOrNull { if (level == null) it.parentId == null else it.id == level }
    val parents = totals.rows.mapNotNullTo(mutableSetOf()) { it.parentId }

    fun row(
        id: CategoryId,
        part: CategoryTotals.Part,
        own: Boolean
    ) = tree[id]?.let {
        LevelRow(ExpenseRow(id, it.name, it.icon, part.amount, part.ratio), opens = !own && id in parents, own = own)
    }
    val below = if (at == null) emptyList() else totals.rows.filter { it.parentId == at.id }
    // Nothing is filed under a branch's root, so the top has no operations of its own.
    val own = at?.takeIf { level != null }?.let { row -> row.self?.let { row(row.id, it, own = true) } }
    val rows = (below.mapNotNull { row(it.id, it.total, own = false) } + listOfNotNull(own))
        .sortedByDescending { it.line.amount?.tenThousandths ?: Long.MIN_VALUE }
    return LevelFigures(
        totals.currency,
        at?.total?.amount,
        at?.total?.ratio.takeIf { level != null },
        rows,
        empty = below.isEmpty() && (level == null || at?.self == null),
    )
}
