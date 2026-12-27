package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.lifecycle.SavedStateHandle
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.fakes.Scenario
import com.github.melancholic.fintrace.core.ui.IconPicker
import com.github.melancholic.fintrace.feature.accounts.AccountFormActions
import com.github.melancholic.fintrace.feature.accounts.AccountFormContent
import com.github.melancholic.fintrace.feature.accounts.AccountFormViewModel
import com.github.melancholic.fintrace.feature.manage.CategoriesActions
import com.github.melancholic.fintrace.feature.manage.CategoriesContent
import com.github.melancholic.fintrace.feature.manage.CategoriesState
import com.github.melancholic.fintrace.feature.manage.CategoriesViewModel
import com.github.melancholic.fintrace.feature.manage.CategoryFormActions
import com.github.melancholic.fintrace.feature.manage.CategoryFormContent
import com.github.melancholic.fintrace.feature.manage.CategoryFormViewModel
import com.github.melancholic.fintrace.feature.manage.CategoryRequest
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalTime

@PreviewLightDark
@Composable
private fun Categories() = CategoryList()

@PreviewFontScale
@Composable
private fun CategoriesAtTextSizes() = CategoryList()

@PreviewLightDark
@Composable
private fun NewCategory() = Category(edit = false)

@PreviewLightDark
@Composable
private fun EditCategory() = Category(edit = true)

@PreviewLightDark
@Composable
private fun NewAccount() = Account(Scenario.ORDINARY)

@PreviewFontScale
@Composable
private fun FirstAccount() = Account(Scenario.EMPTY)

@PreviewLightDark
@Composable
private fun Icons() = Preview(Scenario.ORDINARY, read = {}, page = {
    IconPicker("preview", "Gifts", "icon.giving.gift", onUse = {}, onClose = {})
})

@Composable
private fun CategoryList() = Preview(
    Scenario.ORDINARY,
    read = {
        CategoriesViewModel(ledger, outbox, sync, SavedStateHandle(), MainScope()).state.first {
            it !is CategoriesState.Loading
        }
    },
    page = { CategoriesContent(it, CategoriesActions({}, {}, {}), {}, {}, {}, {}) },
)

@Composable
private fun Category(edit: Boolean) = Preview(
    Scenario.ORDINARY,
    read = { workspace ->
        val tree = ledger.categories(workspace).first()
        val parent = tree.all.first { it.system == null && !it.archived && tree.children(it.id).isNotEmpty() }
        val request = if (edit) CategoryRequest(id = parent.id.value) else CategoryRequest(parentId = tree.root(Kind.EXPENSE).id.value)
        CategoryFormViewModel(request, ledger, outbox, SavedStateHandle(), MainScope()).state.value
    },
    page = { CategoryFormContent(it, CategoryFormActions({}, {}, {}, {}, {}, {}, {}, {})) },
)

@Composable
private fun Account(scenario: Scenario) = Preview(
    scenario,
    read = { AccountFormViewModel(null, ledger, outbox, clock, SavedStateHandle(), MainScope()).state.value },
    page = { AccountFormContent(it, AccountFormActions({}, {}, {}, {}, {}, {}, {}, {}, {}, {}, { LocalTime(12, 0) })) },
)
