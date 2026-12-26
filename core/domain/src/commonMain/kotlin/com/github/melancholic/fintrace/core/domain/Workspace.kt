package com.github.melancholic.fintrace.core.domain

import kotlin.time.Instant

data class Workspace(
    val id: WorkspaceId,
    val name: String,
    val status: WorkspaceStatus,
    val defaultCurrency: String,
    val pulledAt: Instant?, // null: never pulled, so nothing to show yet
    val gone: Boolean, // deleted elsewhere, kept for its unsettled writes
    val writable: Boolean, // NEW or ACTIVE, and not gone
    val firstWriteClosesImport: Boolean, // NEW with nothing queued: the forms say so
)

enum class WorkspaceStatus { NEW, IMPORTING, ACTIVE, ARCHIVED }
