package com.github.melancholic.fintrace.feature.forms

import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import kotlin.time.Instant

private const val TILES = 7

// Those used last; the chosen one always among them.
internal fun recentTiles(
    categories: CategoryTree,
    kind: Kind,
    chosen: Category?
): List<Category> {
    val recent = categories.all
        .filter { it.kind == kind && !it.archived && it.parentId != null }
        .sortedWith(compareByDescending<Category, Instant?>(nullsFirst()) { it.touchedAt }.thenBy { it.name })
        .take(TILES)
    return if (chosen == null || chosen in recent) recent else recent.take(TILES - 1) + chosen
}
