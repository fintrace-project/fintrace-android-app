package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

interface Statistics {
    fun totals(workspace: WorkspaceId): Flow<Fetched<Totals>?> // null: never fetched
}

data class Fetched<out T>(
    val value: T,
    val at: Instant
)

data class Totals(
    val byCurrency: List<Money>,
    val converted: Money?, // null when Core had no rate
    val ratesAsOf: LocalDate?,
    val withoutRate: List<String>, // held, and not in `converted`; none where there is no converted total
)
