package com.github.melancholic.fintrace.feature.forms

import com.github.melancholic.fintrace.core.domain.Account
import com.github.melancholic.fintrace.core.domain.Category
import com.github.melancholic.fintrace.core.domain.CategoryTree
import com.github.melancholic.fintrace.core.domain.RefusalReason
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

// What the form was opened for. [id] is of the entry to edit or repeat, or of the refused write to correct.
data class EntryRequest(
    val transfer: Boolean = false,
    val mode: EntryMode = EntryMode.NEW,
    val id: String? = null,
    val accountId: String? = null,
)

enum class EntryMode { NEW, EDIT, REPEAT, CORRECT }

enum class EntryType { EXPENSE, INCOME, TRANSFER }

sealed interface EntryState {
    data object Loading : EntryState

    // Deleted or refused since its row was drawn.
    data object Gone : EntryState

    // Sent or discarded since it was listed as refused.
    data object Settled : EntryState

    sealed interface Closed : EntryState {
        data object Workspace : Closed

        data class ArchivedAccount(
            val name: String
        ) : Closed

        data object NoAccount : Closed
    }

    data class Form(
        val type: EntryType,
        val types: List<EntryType>,
        val editing: Boolean,
        // As typed; the fields read them when they appear.
        val amount: String,
        val arrival: String,
        // The live ones, with what a corrected change is on already.
        val accounts: List<Account>,
        val targets: List<Account>,
        val account: Account?,
        val target: Account?,
        val twoAmounts: Boolean,
        val categories: CategoryTree,
        val category: Category?,
        val tiles: List<Category>,
        val comment: String,
        val day: LocalDate?, // null: "Now"
        val time: LocalTime?,
        val today: LocalDate,
        val planned: Boolean,
        val closesImport: Boolean,
        val ready: Boolean,
        val refills: Int = 0, // the amount fields start again from the text above when it moves
        val failed: Boolean = false, // the last write did not happen
        val reason: RefusalReason? = null, // of the refused write being corrected
        val currency: String? = null, // of the account left unchosen
    ) : EntryState
}
