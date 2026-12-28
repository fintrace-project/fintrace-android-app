package com.github.melancholic.fintrace.feature.manage

import com.github.melancholic.fintrace.core.domain.AmountText
import com.github.melancholic.fintrace.core.domain.DraftAccount
import com.github.melancholic.fintrace.core.domain.DraftCategory
import com.github.melancholic.fintrace.core.domain.WorkspaceDraft
import com.github.melancholic.fintrace.core.domain.newId
import kotlinx.serialization.Serializable

enum class NewStep { NAME, EXPENSE, INCOME, ACCOUNTS }

@Serializable
data class NewCategory(
    val key: String,
    val name: String,
    val icon: String?,
    val children: List<NewCategory> = emptyList(),
)

@Serializable
data class NewAccount(
    val key: String,
    val name: String,
    val icon: String?,
    val currency: String,
    val balance: String, // as typed; empty: none
    val follows: Boolean, // the workspace's currency, until edited
)

// What Create sends.
@Serializable
data class NewContent(
    val name: String,
    val currency: String,
    val expense: List<NewCategory>,
    val income: List<NewCategory>,
    val accounts: List<NewAccount>,
    val skipped: Set<NewStep> = emptySet(),
) {
    fun withCurrency(code: String) = copy(currency = code, accounts = accounts.map { if (it.follows) it.copy(currency = code) else it })

    fun tree(step: NewStep) = if (step == NewStep.EXPENSE) expense else income

    fun withTree(step: NewStep, tree: List<NewCategory>) = if (step == NewStep.EXPENSE) copy(expense = tree) else copy(income = tree)

    fun toDraft() = WorkspaceDraft(
        name = name.trim(),
        defaultCurrency = currency,
        expense = if (NewStep.EXPENSE in skipped) emptyList() else expense.map { it.toDraft() },
        income = if (NewStep.INCOME in skipped) emptyList() else income.map { it.toDraft() },
        accounts = if (NewStep.ACCOUNTS in skipped) {
            emptyList()
        } else {
            accounts.map {
                DraftAccount(it.key, it.name, it.icon, it.currency, AmountText(it.balance, signed = true).amount)
            }
        },
    )
}

private fun NewCategory.toDraft(): DraftCategory = DraftCategory(key, name, icon, children.map { it.toDraft() })

// A category or an account being changed: a copy, put into the draft by its button alone.
@Serializable
data class NewEditor(
    val step: NewStep,
    val key: String,
    val adding: Boolean,
    val name: String = "",
    val icon: String? = null,
    val children: List<NewCategory> = emptyList(),
    val currency: String = "",
    val balance: String = "",
)

// Everything filled in, kept where it survives the process.
@Serializable
internal data class Wizard(
    val content: NewContent,
    val start: NewContent, // as first suggested: leaving asks only where it differs
    val step: NewStep = NewStep.NAME,
    val editors: List<NewEditor> = emptyList(), // the last is on top
    val sent: Boolean = false, // Create was pressed and no end of it was seen
    val opening: String? = null, // the workspace made, to be opened
    val unknown: Boolean = false, // a send ended without saying whether the workspace was made
    val history: Boolean = false, // how to start: from a history file
    val onImport: Boolean = false, // on the page that takes the file
)

internal fun <T> List<T>.replacedOrAdded(item: T, key: (T) -> String) =
    if (any { key(it) == key(item) }) map { if (key(it) == key(item)) item else it } else this + item

internal fun Wizard.withNewAccountKeys() = copy(content = content.copy(accounts = content.accounts.map { it.copy(key = newId()) }))
