package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.Flow
import kotlin.time.Instant

interface Outbox {
    // Into the queue and onto the local copy in one transaction. Returns at once, online or not.
    suspend fun submit(workspace: WorkspaceId, write: Write)

    fun refused(): Flow<List<RefusedWrite>> // of every workspace
    suspend fun refused(id: WriteId): RefusedWrite? // to fill a form
    suspend fun correct(id: WriteId, write: Write) // new content for the same thing, then resent
    suspend fun resend(id: WriteId) // with the refused ones that wait for it
    suspend fun discard(id: WriteId) // with them too
}

data class RefusedWrite(
    val id: WriteId,
    val workspace: Workspace,
    val write: Write,
    val madeAt: Instant,
    val refusal: Refusal,
    val waitsFor: WriteId?, // a refused create of something this one names: settle that first
    val waiting: Int, // how many wait for this one
)

data class Refusal(
    val code: String, // Core's; one the app does not know falls back to general words
    val fields: Set<String>, // the request's fields Core named, 'name', 'source.amount'
    val traceId: String?,
)
