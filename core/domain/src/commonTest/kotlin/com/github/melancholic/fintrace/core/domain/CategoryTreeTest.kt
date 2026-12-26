package com.github.melancholic.fintrace.core.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class CategoryTreeTest {
    private val root = category("Expenses", parent = null, system = SystemCategory.EXPENSE_ROOT)
    private val others = category("Others", system = SystemCategory.EXPENSE_OTHERS)
    private val food = category("Food", usedAt = 10)
    private val groceries = category("Groceries", parent = "Food", usedAt = 5)
    private val bakery = category("Bakery", parent = "Groceries")
    private val restaurants = category("Restaurants", parent = "Food", usedAt = 9)
    private val home = category("Home", usedAt = 20)
    private val books = category("Books")
    private val closed = category("Closed", archived = true)
    private val underClosed = category("Under closed", parent = "Closed", archived = true)
    private val income = category("Income", parent = null, kind = Kind.INCOME, system = SystemCategory.INCOME_ROOT)
    private val incomeOthers = category("Income others", "Income", Kind.INCOME, system = SystemCategory.INCOME_OTHERS)
    private val salary = category("Salary", "Income", Kind.INCOME)

    private val tree = CategoryTree(
        listOf(
            root,
            others,
            books,
            food,
            groceries,
            bakery,
            restaurants,
            home,
            closed,
            underClosed,
            income,
            incomeOthers,
            salary,
        ),
    )

    private fun category(
        name: String,
        parent: String? = "Expenses",
        kind: Kind = Kind.EXPENSE,
        usedAt: Long? = null,
        archived: Boolean = false,
        system: SystemCategory? = null,
    ) = Category(
        id = CategoryId(name),
        parentId = parent?.let(::CategoryId),
        name = name,
        kind = kind,
        icon = null,
        archived = archived,
        system = system,
        touchedAt = usedAt?.let(Instant::fromEpochSeconds),
        pending = false,
    )

    @Test
    fun `system categories are found by their code`() {
        assertEquals(root, tree.root(Kind.EXPENSE))
        assertEquals(others, tree.others(Kind.EXPENSE))
        assertEquals(income, tree.root(Kind.INCOME))
        assertEquals(incomeOthers, tree.others(Kind.INCOME))
    }

    @Test
    fun `children are the live ones, the last used first and the never used by name`() {
        assertEquals(listOf(home, food, books, others), tree.children(root.id))
        assertEquals(emptyList(), tree.children(bakery.id))
    }

    @Test
    fun `a path runs from below the root`() {
        assertEquals(listOf(food, groceries, bakery), tree.path(bakery.id))
        assertEquals(emptyList(), tree.path(root.id))
        assertEquals(emptyList(), tree.path(CategoryId("unknown")))
        assertNull(tree[CategoryId("unknown")])
    }

    @Test
    fun `a category moves within its branch, never under itself, Others or an archived one`() {
        assertEquals(listOf(root, home, books), tree.moveTargets(food.id))
        assertEquals(listOf(root, home, food, restaurants, groceries, books), tree.moveTargets(bakery.id))
        assertEquals(listOf(income), tree.moveTargets(salary.id))
        assertEquals(emptyList(), tree.moveTargets(others.id))
    }

    @Test
    fun `only an archived category under a live parent can be restored`() {
        assertEquals(listOf(closed), tree.restorable(Kind.EXPENSE))
        assertEquals(emptyList(), tree.restorable(Kind.INCOME))
    }

    @Test
    fun `a circle of parents ends the path`() {
        val circle = CategoryTree(listOf(category("A", parent = "B"), category("B", parent = "A")))

        assertEquals(listOf("B", "A"), circle.path(CategoryId("A")).map { it.name })
    }
}
