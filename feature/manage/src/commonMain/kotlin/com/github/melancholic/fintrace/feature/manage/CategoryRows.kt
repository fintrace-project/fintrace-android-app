package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.SystemCategory

data class CategoryRow(
    val category: Category,
    val depth: Int, // 0 under the root
)

// A list being tidied does not reorder itself by use.
internal val BY_NAME = compareBy<Category>({ it.name.lowercase() }, { it.name }, { it.id.value })

internal val Category.isOthers get() = system == SystemCategory.INCOME_OTHERS || system == SystemCategory.EXPENSE_OTHERS

// The live tree below the root, each category followed by what is inside it; Others is left out.
internal fun CategoryTree.rows(kind: Kind): List<CategoryRow> {
    fun inside(parent: Category, depth: Int): List<CategoryRow> = children(parent.id)
        .filterNot { it.isOthers }
        .sortedWith(BY_NAME)
        .flatMap { listOf(CategoryRow(it, depth)) + inside(it, depth + 1) }
    return inside(root(kind), 0)
}
