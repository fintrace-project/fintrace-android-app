package com.github.melancholic.fintrace.core.ui

import com.github.melancholic.fintrace.core.domain.FeedPage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.mapNotNull

const val FEED_PAGE = 50

// A feed read a page further each time its end is reached.
class FeedPaging(
    private val page: Int = FEED_PAGE
) {
    private val limit = MutableStateFlow(page)
    private var shown = page

    fun older() {
        // Once per page shown, however often the end of the list comes into view.
        if (limit.value <= shown) limit.value = shown + page
    }

    // The feed starts with what is planned: a longer one is asked for until it reaches past today.
    @OptIn(ExperimentalCoroutinesApi::class)
    fun pages(feed: (limit: Int) -> Flow<FeedPage>): Flow<FeedPage> = limit.flatMapLatest { wanted ->
        feed(wanted).mapNotNull { page ->
            if (page.hasOlder && page.items.all { it.planned }) {
                limit.value = wanted * 2
                null
            } else {
                shown = wanted
                page
            }
        }
    }
}
