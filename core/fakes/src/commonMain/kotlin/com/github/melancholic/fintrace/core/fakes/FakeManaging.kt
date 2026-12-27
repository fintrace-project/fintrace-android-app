package com.github.melancholic.fintrace.core.fakes

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Amount
import com.github.melancholic.fintrace.core.domain.Balance
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.Write

// What a write of an account or a category makes of the lists, as the local copy would show it.
internal fun Book.managed(write: Write): Book = when (write) {
    is Write.CreateAccount -> copy(
        accounts = accounts + Account(
            write.id,
            write.name,
            write.currency,
            write.icon,
            archived = false,
            Balance(write.initialBalance?.value ?: Amount(0), estimated = true, waiting = 1),
            touchedAt = null,
            pending = true,
        ),
    )

    is Write.ReviseAccount -> account(write.id.value) { it.copy(name = write.name, icon = write.icon) }

    is Write.ArchiveAccount -> account(write.id.value) { it.copy(archived = true) }

    is Write.RestoreAccount -> account(write.id.value) { it.copy(archived = false) }

    is Write.CreateCategory -> copy(
        categories = categories + Category(
            write.id,
            write.content.parentId,
            write.content.name,
            write.kind,
            write.content.icon,
            archived = false,
            system = null,
            touchedAt = null,
            pending = true,
        ),
    )

    is Write.ReviseCategory -> category(write.id) {
        it.copy(parentId = write.content.parentId, name = write.content.name, icon = write.content.icon)
    }

    // What is inside goes with it, and is not restored with it.
    is Write.ArchiveCategory -> {
        val tree = CategoryTree(categories)
        copy(categories = categories.map { if (tree.path(it.id).any { p -> p.id == write.id }) it.copy(archived = true) else it })
    }

    is Write.RestoreCategory -> category(write.id) { it.copy(archived = false) }

    else -> this
}

private fun Book.account(id: String, change: (Account) -> Account) =
    copy(accounts = accounts.map { if (it.id.value == id) change(it).copy(pending = true) else it })

private fun Book.category(id: CategoryId, change: (Category) -> Category) =
    copy(categories = categories.map { if (it.id == id) change(it).copy(pending = true) else it })
