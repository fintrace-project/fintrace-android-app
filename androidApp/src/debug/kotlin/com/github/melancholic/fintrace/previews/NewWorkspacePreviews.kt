package com.github.melancholic.fintrace.previews

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.PreviewFontScale
import androidx.compose.ui.tooling.preview.PreviewLightDark
import com.github.melancholic.fintrace.core.ui.FintraceTheme
import com.github.melancholic.fintrace.feature.manage.NewAccount
import com.github.melancholic.fintrace.feature.manage.NewCategory
import com.github.melancholic.fintrace.feature.manage.NewContent
import com.github.melancholic.fintrace.feature.manage.NewEditor
import com.github.melancholic.fintrace.feature.manage.NewStep
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceActions
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceContent
import com.github.melancholic.fintrace.feature.manage.NewWorkspaceState
import org.jetbrains.compose.resources.ExperimentalResourceApi
import org.jetbrains.compose.resources.PreviewContextConfigurationEffect

private val FOOD = NewCategory(
    "food",
    "Food",
    "icon.food.restaurant",
    listOf(NewCategory("groceries", "Groceries", "icon.food.groceries"), NewCategory("cafes", "Cafes", "icon.food.cafe")),
)

private val CONTENT = NewContent(
    "My finances",
    "EUR",
    expense = listOf(FOOD, NewCategory("home", "Home", "icon.home.house"), NewCategory("care", "Personal care", null)),
    income = listOf(NewCategory("salary", "Salary", "icon.work.salary")),
    accounts = listOf(
        NewAccount("current", "Current", "icon.finance.card", "EUR", "100", follows = false),
        NewAccount("cash", "Cash", "icon.finance.cash", "EUR", "0", follows = true),
    ),
)

private fun editing(
    step: NewStep,
    editor: NewEditor? = null,
    offline: Boolean = false,
) = NewWorkspaceState.Editing(
    CONTENT,
    step,
    editor,
    editorProblem = null,
    nameProblem = null,
    refusal = null,
    unknownOutcome = false,
    blocked = null,
    suggested = true,
    offline = offline,
    canCreateNow = true,
    edited = false,
    seeded = true,
    depth = if (editor == null) 0 else 1,
)

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Name() = Page(editing(NewStep.NAME))

@PreviewLightDark
@Composable
private fun NameOffline() = Page(editing(NewStep.NAME, offline = true))

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Expense() = Page(editing(NewStep.EXPENSE))

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Accounts() = Page(editing(NewStep.ACCOUNTS))

@PreviewLightDark
@Composable
private fun Category() = Page(
    editing(NewStep.EXPENSE, NewEditor(NewStep.EXPENSE, "food", adding = false, "Food", FOOD.icon, FOOD.children)),
)

@PreviewLightDark
@Composable
private fun Account() = Page(
    editing(
        NewStep.ACCOUNTS,
        NewEditor(NewStep.ACCOUNTS, "current", adding = false, "Current", currency = "EUR", balance = "100"),
    ),
)

@PreviewLightDark
@Composable
private fun Sending() = Page(NewWorkspaceState.Sending("My finances", 3, 5))

@PreviewLightDark
@PreviewFontScale
@Composable
private fun Failed() = Page(NewWorkspaceState.Failed("My finances", listOf("Savings", "Cash"), refusal = null))

@OptIn(ExperimentalResourceApi::class)
@Composable
private fun Page(state: NewWorkspaceState) {
    PreviewContextConfigurationEffect()
    FintraceTheme { NewWorkspaceContent(state, NewWorkspaceActions()) }
}
