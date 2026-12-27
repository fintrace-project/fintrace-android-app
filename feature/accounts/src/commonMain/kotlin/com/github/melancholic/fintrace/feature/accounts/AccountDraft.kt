package com.github.melancholic.fintrace.feature.accounts

import androidx.lifecycle.SavedStateHandle

// The balance is dated when the account is added.
internal const val NOW = "now"

// What is filled in, kept where it survives the process.
internal data class AccountDraft(
    val id: String, // of what will be written: made once, so that one form adds one account
    val name: String = "",
    val icon: String? = null,
    val currency: String,
    val value: String = "", // what is on it, as typed
    val date: String = NOW, // [NOW], or a local date and time
) {
    fun save(state: SavedStateHandle, prefix: String = DRAFT) {
        state[prefix + "id"] = id
        state[prefix + "name"] = name
        state[prefix + "icon"] = icon
        state[prefix + "currency"] = currency
        state[prefix + "value"] = value
        state[prefix + "date"] = date
    }

    companion object {
        // The route's arguments are in the same handle, under their own names. A correction never reads as a new account.
        const val DRAFT = "draft."
        const val CORRECT = "correct."

        // The edited account as the form found it.
        const val ORIGINAL = "original."

        fun restore(state: SavedStateHandle, prefix: String = DRAFT): AccountDraft? {
            fun text(key: String) = state.get<String>(prefix + key)
            return AccountDraft(
                id = text("id") ?: return null,
                name = text("name").orEmpty(),
                icon = text("icon"),
                currency = text("currency") ?: return null,
                value = text("value").orEmpty(),
                date = text("date") ?: NOW,
            )
        }
    }
}
