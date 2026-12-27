package com.github.melancholic.fintrace.feature.forms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.CategoryId
import com.github.melancholic.fintrace.core.domain.Kind
import com.github.melancholic.fintrace.core.domain.Money
import com.github.melancholic.fintrace.core.ui.ActionButton
import com.github.melancholic.fintrace.core.ui.FormMessage
import com.github.melancholic.fintrace.core.ui.formatDate
import com.github.melancholic.fintrace.core.ui.formatMoney
import com.github.melancholic.fintrace.core.ui.formatTime
import com.github.melancholic.fintrace.feature.forms.resources.Res
import com.github.melancholic.fintrace.feature.forms.resources.book_action
import com.github.melancholic.fintrace.feature.forms.resources.book_closed
import com.github.melancholic.fintrace.feature.forms.resources.book_refused
import com.github.melancholic.fintrace.feature.forms.resources.book_stale
import com.github.melancholic.fintrace.feature.forms.resources.book_text_found
import com.github.melancholic.fintrace.feature.forms.resources.book_text_spent
import com.github.melancholic.fintrace.feature.forms.resources.book_title_found
import com.github.melancholic.fintrace.feature.forms.resources.book_title_spent
import com.github.melancholic.fintrace.feature.forms.resources.entry_loading
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf

class BookActions(
    val category: (CategoryId) -> Unit,
    val comment: (String) -> Unit,
    val book: () -> Unit,
)

// [opening] tells one opening of the sheet from the next, so that what was typed is not kept.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookSheet(
    request: BookRequest,
    opening: String,
    onClose: () -> Unit
) {
    val model = koinViewModel<BookViewModel>(key = opening) { parametersOf(request) }
    val state by model.state.collectAsStateWithLifecycle()
    val done by model.done.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    LaunchedEffect(done) {
        if (done) {
            focus.clearFocus()
            onClose()
        }
    }
    ModalBottomSheet(
        onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        BookContent(state, BookActions(model::category, model::comment, model::book))
    }
}

// The fields scroll, the button stays in view.
@Composable
fun BookContent(state: BookState, actions: BookActions) {
    val form = state as? BookState.Form
    var choosing by rememberSaveable { mutableStateOf(false) }
    // Its own surface, so that it reads the same outside the sheet, in a preview.
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                when (state) {
                    BookState.Loading -> FormMessage(stringResource(Res.string.entry_loading))
                    BookState.Closed -> FormMessage(stringResource(Res.string.book_closed))
                    BookState.Stale -> FormMessage(stringResource(Res.string.book_stale))
                    BookState.Refused -> FormMessage(stringResource(Res.string.book_refused))
                    is BookState.Form -> Fields(state, actions, onAll = { choosing = true })
                }
            }
            form?.let {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
                    if (it.failed) Failure()
                    ActionButton(stringResource(Res.string.book_action, figure(it)), actions.book, Modifier.fillMaxWidth())
                }
            }
        }
    }
    if (form != null && choosing) {
        CategorySheet(
            form.categories,
            form.booking.kind,
            form.category.id,
            onChoose = {
                actions.category(it)
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}

@Composable
private fun figure(form: BookState.Form) = formatMoney(Money(form.booking.amount, form.currency))

@Composable
private fun Fields(
    state: BookState.Form,
    actions: BookActions,
    onAll: () -> Unit
) {
    val found = state.booking.kind == Kind.INCOME
    val at = state.balanceAt.local
    Text(
        stringResource(if (found) Res.string.book_title_found else Res.string.book_title_spent, figure(state)),
        Modifier.padding(horizontal = 4.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        stringResource(
            if (found) Res.string.book_text_found else Res.string.book_text_spent,
            state.account,
            formatDate(at.date, state.today),
            formatTime(at),
        ),
        Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    Categories(state.tiles, state.category.id, onChoose = actions.category, onAll = onAll)
    Column(Modifier.padding(top = 8.dp)) {
        Comment(state.comment, actions.comment, MaterialTheme.colorScheme.surfaceVariant)
    }
}
