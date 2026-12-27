package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.data.db.Workspace
import kotlin.time.Instant

// The one order of the workspaces, for the list and for the pull. The sort is stable: ties keep Core's order.
internal val byRecentUse: Comparator<Workspace> = compareByDescending<Workspace, Instant?>(nullsFirst()) { it.touched() }

// `touched_at` is as Core sent it, offset included: as text it does not sort by time.
private fun Workspace.touched(): Instant? = touched_at?.let(Instant::parseOrNull)

// Kept in `cached_answer` under no workspace once Core's list was saved.
internal const val NO_WORKSPACE = ""
internal const val LIST_FETCHED = "workspaces"
