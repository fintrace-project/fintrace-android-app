package com.github.melancholic.fintrace.feature.manage

import androidx.lifecycle.SavedStateHandle

// What is filled in, kept where it survives the process.
internal data class CategoryDraft(
    val id: String, // of what will be written: made once, so that one form adds one category
    val parent: String,
    val name: String = "",
    val icon: String? = null,
) {
    fun save(state: SavedStateHandle, prefix: String = DRAFT) {
        state[prefix + "id"] = id
        state[prefix + "parent"] = parent
        state[prefix + "name"] = name
        state[prefix + "icon"] = icon
    }

    companion object {
        // The route's arguments are in the same handle, under their own names. A correction never reads as a new category.
        const val DRAFT = "draft."
        const val CORRECT = "correct."

        // The edited category as the form found it.
        const val ORIGINAL = "original."

        fun restore(state: SavedStateHandle, prefix: String = DRAFT): CategoryDraft? {
            fun text(key: String) = state.get<String>(prefix + key)
            return CategoryDraft(
                id = text("id") ?: return null,
                parent = text("parent") ?: return null,
                name = text("name").orEmpty(),
                icon = text("icon"),
            )
        }
    }
}
