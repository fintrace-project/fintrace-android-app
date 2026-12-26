package com.github.melancholic.fintrace.feature.forms

import androidx.lifecycle.SavedStateHandle

// The date of a new entry, or of one taken back to "now".
internal const val NOW = "now"

// The route's arguments are in the same handle, under their own names.
private const val PREFIX = "draft."

// What is filled in, kept where it survives the process.
internal data class Draft(
    val id: String, // of what will be written: made once, so that one form adds one thing
    val mode: EntryMode,
    val type: EntryType,
    val amount: String = "",
    val arrival: String = "",
    val account: String? = null,
    val target: String? = null,
    val category: String? = null,
    val date: String = NOW, // [NOW], a local date and time, or empty: as the edited entry has it
    val comment: String = "",
) {
    fun save(state: SavedStateHandle) {
        state[PREFIX + "id"] = id
        state[PREFIX + "mode"] = mode.name
        state[PREFIX + "type"] = type.name
        state[PREFIX + "amount"] = amount
        state[PREFIX + "arrival"] = arrival
        state[PREFIX + "account"] = account
        state[PREFIX + "target"] = target
        state[PREFIX + "category"] = category
        state[PREFIX + "date"] = date
        state[PREFIX + "comment"] = comment
    }

    companion object {
        fun restore(state: SavedStateHandle): Draft? {
            fun text(key: String) = state.get<String>(PREFIX + key)
            return Draft(
                id = text("id") ?: return null,
                mode = EntryMode.valueOf(text("mode") ?: return null),
                type = EntryType.valueOf(text("type") ?: return null),
                amount = text("amount").orEmpty(),
                arrival = text("arrival").orEmpty(),
                account = text("account"),
                target = text("target"),
                category = text("category"),
                date = text("date") ?: NOW,
                comment = text("comment").orEmpty(),
            )
        }
    }
}
