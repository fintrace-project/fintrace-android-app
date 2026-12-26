package com.github.melancholic.fintrace.core.domain

private val BY_RECENT_USE =
    compareByDescending<Category, kotlin.time.Instant?>(nullsFirst()) { it.touchedAt }.thenBy { it.name }.thenBy { it.id.value }

// The tree's questions, asked by the forms and by the managing screens alike.
class CategoryTree(
    val all: List<Category>
) {
    private val byId = all.associateBy { it.id }
    private val liveByParent = all.filterNot { it.archived }.groupBy { it.parentId }

    operator fun get(id: CategoryId): Category? = byId[id]

    fun root(kind: Kind): Category = system(if (kind == Kind.INCOME) SystemCategory.INCOME_ROOT else SystemCategory.EXPENSE_ROOT)

    fun others(kind: Kind): Category = system(if (kind == Kind.INCOME) SystemCategory.INCOME_OTHERS else SystemCategory.EXPENSE_OTHERS)

    // Live ones, most recently used first.
    fun children(id: CategoryId): List<Category> = liveByParent[id].orEmpty().sortedWith(BY_RECENT_USE)

    // From below the root down to it.
    fun path(id: CategoryId): List<Category> {
        val path = LinkedHashSet<Category>()
        var next = byId[id]
        // A move queued here over one pulled from elsewhere can close a circle: `add` ends the walk.
        while (next?.parentId != null && path.add(next)) next = byId[next.parentId]
        return path.toList().asReversed()
    }

    // Not itself, its subtree, Others or archived.
    fun moveTargets(id: CategoryId): List<Category> {
        val moved = byId[id]?.takeIf { it.system == null } ?: return emptyList()

        fun from(target: Category): List<Category> =
            if (target.id == id || target.isOthers) emptyList() else listOf(target) + children(target.id).flatMap(::from)
        return from(root(moved.kind))
    }

    // Archived, under a live parent.
    fun restorable(kind: Kind): List<Category> = all
        .filter { it.kind == kind && it.archived && it.parentId?.let(byId::get)?.archived == false }
        .sortedWith(BY_RECENT_USE)

    private fun system(code: SystemCategory) = all.first { it.system == code }

    private val Category.isOthers get() = system == SystemCategory.INCOME_OTHERS || system == SystemCategory.EXPENSE_OTHERS
}
