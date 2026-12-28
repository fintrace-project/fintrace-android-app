package com.github.melancholic.fintrace.core.domain

import kotlinx.coroutines.flow.StateFlow
import kotlinx.io.RawSource

// The importer takes 50 MB a request, the multipart framing included.
const val IMPORT_MAX_BYTES = 50L * 1024 * 1024 - 4 * 1024

interface Import {
    val state: StateFlow<ImportState> // outlives the screen: leaving it does not stop an upload
    fun start(target: ImportTarget, file: ImportFile)
    fun dismiss() // back to Idle, once the end was read
}

sealed interface ImportTarget {
    data class New(
        val name: String,
        val defaultCurrency: String
    ) : ImportTarget

    // NEW, with nothing queued for it here.
    data class Existing(
        val workspace: WorkspaceId
    ) : ImportTarget
}

// What the phone's own file picker gave: read as a stream, never copied or parsed.
interface ImportFile {
    val name: String
    val size: Long? // null when the provider does not say
    fun open(): RawSource
}

sealed interface ImportState {
    data object Idle : ImportState

    data class Running(
        // Null until the workspace is created.
        val workspace: WorkspaceId?
    ) : ImportState

    // Core's counts; null when the end was read from the workspace's status alone.
    data class Done(
        val workspace: WorkspaceId,
        val accounts: Int?,
        val categories: Int?,
        val operations: Int?
    ) : ImportState

    data class Refused(
        val workspace: WorkspaceId?,
        val refusal: Refusal
    ) : ImportState

    data class Stopped(
        val workspace: WorkspaceId?,
        val why: Interruption
    ) : ImportState

    // UNKNOWN: the connection or a gateway gave up, and the import may still finish in Core.
    enum class Interruption { OFFLINE, SIGN_IN_NEEDED, TOO_LARGE, UNKNOWN }
}
