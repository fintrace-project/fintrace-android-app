package com.github.melancholic.fintrace.feature.feed

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.melancholic.fintrace.core.domain.FeedItem
import com.github.melancholic.fintrace.core.ui.EmptyState
import com.github.melancholic.fintrace.core.ui.FeedList
import com.github.melancholic.fintrace.core.ui.FintraceIcons
import com.github.melancholic.fintrace.core.ui.FirstPullPage
import com.github.melancholic.fintrace.core.ui.LoadingState
import com.github.melancholic.fintrace.core.ui.PageScaffold
import com.github.melancholic.fintrace.feature.feed.resources.Res
import com.github.melancholic.fintrace.feature.feed.resources.feed_loading
import com.github.melancholic.fintrace.feature.feed.resources.feed_none
import com.github.melancholic.fintrace.feature.feed.resources.feed_none_text
import com.github.melancholic.fintrace.feature.feed.resources.feed_title
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

@Composable
fun FeedScreen(onEntry: (FeedItem) -> Unit) {
    val model = koinViewModel<FeedViewModel>()
    val state by model.state.collectAsStateWithLifecycle()
    FeedContent(state, onEntry, onOlder = model::older, onRetry = model::retry)
}

@Composable
fun FeedContent(
    state: FeedState,
    onEntry: (FeedItem) -> Unit,
    onOlder: () -> Unit,
    onRetry: () -> Unit,
) {
    PageScaffold(stringResource(Res.string.feed_title)) { insets ->
        val page = Modifier.padding(insets)
        when (state) {
            FeedState.Loading -> LoadingState(stringResource(Res.string.feed_loading), page)

            is FeedState.NeverPulled -> FirstPullPage(state.stage, onRetry, page)

            is FeedState.Loaded ->
                if (state.planned.isEmpty() && state.past.isEmpty() && !state.hasOlder) {
                    EmptyState(
                        FintraceIcons.list,
                        stringResource(Res.string.feed_none),
                        page,
                        text = stringResource(Res.string.feed_none_text).takeIf { state.editable },
                    )
                } else {
                    FeedList(
                        planned = state.planned,
                        past = state.past,
                        today = state.today,
                        hasOlder = state.hasOlder,
                        onOlder = onOlder,
                        none = stringResource(Res.string.feed_none),
                        modifier = page,
                        spent = state.spent,
                        onOpen = onEntry.takeIf { state.editable },
                    )
                }
        }
    }
}
