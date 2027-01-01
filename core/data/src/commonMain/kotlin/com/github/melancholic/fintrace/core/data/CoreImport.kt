package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.ImportUpload
import com.github.melancholic.fintrace.core.api.ListedWorkspace
import com.github.melancholic.fintrace.core.api.NoVerdict
import com.github.melancholic.fintrace.core.api.contract.WorkspaceStatus
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.IMPORT_MAX_BYTES
import com.github.melancholic.fintrace.core.domain.Import
import com.github.melancholic.fintrace.core.domain.ImportFile
import com.github.melancholic.fintrace.core.domain.ImportState
import com.github.melancholic.fintrace.core.domain.ImportState.Interruption
import com.github.melancholic.fintrace.core.domain.ImportTarget
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.Sync
import com.github.melancholic.fintrace.core.domain.WorkspaceId
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.io.Source
import kotlinx.io.buffered
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

// The importer parses before Core hears of anything: NEW is remarked on only when it lasts.
private const val READS_AS_NEW = 4

private data class Made(
    val name: String,
    val currency: String
)

private enum class Status { NEW, IMPORTING, OVER, GONE, UNKNOWN }

// What the file meets in the workspace: an earlier send of this phone's not yet accounted for, and unsettled writes.
private data class Claim(
    val before: Long?,
    val waiting: Boolean,
    val refused: Boolean,
)

// Straight to the importer, never through the queue. The upload is sent once for each start.
internal class CoreImport(
    private val session: Session,
    private val tokens: AccessTokens,
    private val connection: Connection,
    private val engine: HttpClientEngine,
    private val sync: Sync,
    private val newWorkspaces: NewWorkspaces,
    private val store: LocalStore,
    private val zone: () -> String,
    private val scope: CoroutineScope,
    private val pause: Duration = 5.seconds,
    private val time: Clock = Clock.System,
) : Import {
    private val current = MutableStateFlow<ImportState>(ImportState.Idle)
    override val state = current.asStateFlow()

    private val owner = MutableStateFlow<String?>(null)

    // Created by an import that has not succeeded yet, for the next one of the same name to use.
    private val made = MutableStateFlow<Map<Made, String>>(emptyMap())

    // The last start's work, which may outlive the end it first told.
    internal var running: Job? = null
        private set

    init {
        // Unconfined: a run must be cancelled before anything else happens as another user.
        scope.launch(Dispatchers.Unconfined) {
            session.state.map(::signedInUser).distinctUntilChanged().collect {
                if (owner.value == it) return@collect
                running?.cancel()
                owner.value = null
                made.value = emptyMap()
                current.value = ImportState.Idle
            }
        }
    }

    override fun start(target: ImportTarget, file: ImportFile) {
        val user = signedInUser(session.state.value) ?: return
        if (!current.value.takesAnother) return
        // Cancelled first, so that a run still watching an earlier end cannot write over this one.
        val previous = running?.apply { cancel() }
        current.value = ImportState.Running((target as? ImportTarget.Existing)?.workspace)
        owner.value = user
        val run = scope.launch(start = CoroutineStart.LAZY) {
            // Its last write must not land on this run's mark.
            previous?.join()
            Run(user, target, file).run()
        }
        // Known before it starts, so that a change of user finds it to cancel.
        running = run
        run.start()
    }

    override fun dismiss() {
        if (!current.value.takesAnother) return
        running?.cancel()
        current.value = ImportState.Idle
    }

    // Not while one is sending, nor while its end is being looked for.
    private val ImportState.takesAnother
        get() = this !is ImportState.Running && !(this is ImportState.Stopped && why == Interruption.UNKNOWN)

    private inner class Run(
        private val user: String,
        private val target: ImportTarget,
        private val file: ImportFile,
    ) {
        private var workspace = (target as? ImportTarget.Existing)?.workspace?.value

        private val id get() = workspace?.let(::WorkspaceId)

        // Opened once: a provider may fetch the file anew at every opening.
        private var source: Source? = null

        // The mark to leave on the workspace; [claimed] once there is one of ours to replace.
        private var keep: Long? = null
        private var claimed = false

        suspend fun run() {
            val end = try {
                UserClient(user, session, tokens, connection, engine).use { end(it) }
            } catch (e: CoreRefusal) {
                refused(if (e.status == 404) "WORKSPACE_NOT_FOUND" else e.problem.code, e.problem.traceId, e.refusal().fields)
            } catch (e: NoVerdict) {
                ensureRunning()
                notSent(e)
            } catch (_: SignInNeeded) {
                stopped(Interruption.SIGN_IN_NEEDED)
            } catch (e: Exception) {
                ensureRunning()
                logFailure("before an import", e)
                stopped(Interruption.OFFLINE)
            } finally {
                source?.close()
            }
            ensureRunning()
            if (claimed) {
                // A full disk, or a copy erased meanwhile: the end is told all the same, and the mark runs out.
                try {
                    mark(keep)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logFailure("after an import", e)
                }
            }
            if (end is ImportState.Done) made.update { all -> all.filterValues { it != end.workspace.value } }
            publish(end)
            sync.request()
        }

        private suspend fun end(core: UserClient): ImportState {
            if ((file.size ?: 0) > IMPORT_MAX_BYTES) return stopped(Interruption.TOO_LARGE)
            // Before anything is created for it.
            val picked = try {
                file.open().buffered().also { source = it }.takeIf { it.request(1) } ?: return refused("FILE_EMPTY")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return refused("FILE_UNREADABLE")
            }
            val into = workspace ?: newWorkspace(core, target as ImportTarget.New)
            workspace = into
            publish(ImportState.Running(id))
            val claim = claim(into)
            return when {
                claim.refused -> refused("WRITES_REFUSED")

                claim.waiting -> refused("WRITES_WAITING")

                else -> when (status(core, into)) {
                    Status.NEW -> upload(core, into, picked, claim.before)
                    Status.IMPORTING -> claim.before?.let { settled(core, into, it) } ?: refused("IMPORT_BUSY")
                    Status.GONE -> refused("WORKSPACE_NOT_FOUND")
                    Status.OVER -> if (claim.before != null) over() else refused("WORKSPACE_NOT_IMPORTABLE")
                    Status.UNKNOWN -> refused("WORKSPACE_NOT_IMPORTABLE")
                }
            }
        }

        // Marked and looked at in one transaction: an entry is made before it, and seen, or after it, and refused.
        private suspend fun claim(into: String): Claim {
            val claim = local().write {
                val now = time.now()
                val before = markedSince(into, now)
                mark(into, before ?: now.toEpochMilliseconds())
                val refused = queuedWriteQueries.refusedWrites().executeAsList().count { it.workspace_id == into }
                val unsettled = queuedWriteQueries.unsettledOfWorkspace(into).executeAsOne()
                Claim(before, waiting = unsettled > refused, refused = refused > 0)
            }
            keep = claim.before
            claimed = true
            return claim
        }

        private suspend fun mark(since: Long?) {
            val into = workspace ?: return
            store.current()?.write { mark(into, since) }
        }

        private suspend fun local() = checkNotNull(store.current())

        // An over workspace after a send of ours: the history is taken to be there, without its counts.
        private fun over(): ImportState {
            keep = null
            return done()
        }

        private suspend fun newWorkspace(core: UserClient, new: ImportTarget.New): String {
            val key = Made(new.name, new.defaultCurrency)
            made.value[key]?.let {
                val status = status(core, it)
                if (status != Status.GONE && status != Status.OVER) return it
            }
            return newWorkspaces.create(core, user, new.name, new.defaultCurrency)
                .also { created -> made.update { it + (key to created) } }
        }

        private suspend fun status(core: UserClient, id: String): Status {
            val listed = core.listed().firstOrNull { it.id == id } ?: return Status.GONE
            return when ((listed as? ListedWorkspace.Readable)?.workspace?.status) {
                null -> Status.UNKNOWN
                WorkspaceStatus.NEW -> Status.NEW
                WorkspaceStatus.IMPORTING -> Status.IMPORTING
                WorkspaceStatus.ACTIVE, WorkspaceStatus.ARCHIVED -> Status.OVER
                WorkspaceStatus.DELETED -> Status.GONE
            }
        }

        private suspend fun upload(
            core: UserClient,
            into: String,
            picked: Source,
            before: Long?,
        ): ImportState {
            val upload = ImportUpload({ picked }, zone(), IMPORT_MAX_BYTES)
            val sentAt = time.now().toEpochMilliseconds()
            mark(sentAt)
            val answer = try {
                Result.success(core.once { import(into, upload) })
            } catch (e: Exception) {
                ensureRunning()
                Result.failure(e)
            }
            // What became of the body says more than the answer to a body cut short.
            if (upload.tooLarge) return stopped(Interruption.TOO_LARGE)
            if (upload.unreadable) return refused("FILE_UNREADABLE")
            answer.onSuccess {
                if (it.failed) return refused("IMPORT_FAILED")
                keep = null
                return done(it.accounts, it.categories, it.operations)
            }
            return when (val e = answer.exceptionOrNull()) {
                is CoreRefusal -> when {
                    e.status == 413 -> stopped(Interruption.TOO_LARGE)

                    // An earlier send of ours, still at work or already done.
                    e.problem.code == "WORKSPACE_NOT_IMPORTABLE" && before != null -> settled(core, into, sentAt)

                    else -> refused(e.problem.code, e.problem.traceId, e.refusal().fields)
                }

                is NoVerdict -> when {
                    e.status == 401 -> signedOutOrRenewed()
                    else -> answered(e) ?: settled(core, into, sentAt)
                }

                is SignInNeeded -> stopped(Interruption.SIGN_IN_NEEDED)

                else -> {
                    e?.let { logFailure("import", it) }
                    if (upload.sent) settled(core, into, sentAt) else stopped(Interruption.OFFLINE)
                }
            }
        }

        // Every 401 comes before Core has anything. The file is not sent again by itself.
        private suspend fun signedOutOrRenewed(): ImportState {
            val token = try {
                tokens.current()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No network to renew with: the next press finds out.
                return refused("TOKEN_RENEWED")
            }
            return if (token == null) stopped(Interruption.SIGN_IN_NEEDED) else refused("TOKEN_RENEWED")
        }

        // The end an answer without a verdict still tells; null when the import may be running or done.
        private fun answered(e: NoVerdict): ImportState? {
            val code = e.problem?.code
            return when {
                e.status == 413 -> stopped(Interruption.TOO_LARGE)

                // The importer's words for nothing having reached Core, or Core not having taken it.
                code in NOTHING_IMPORTED -> refused(code!!, e.problem?.traceId)

                e.status == 403 || e.status in 300..399 -> refused("ACCESS_DENIED", e.problem?.traceId)

                e.status in 400..499 -> refused(code ?: "HTTP_${e.status}", e.problem?.traceId)

                else -> null
            }
        }

        // Before the upload nothing can have been imported, whatever the answer was.
        private fun notSent(e: NoVerdict) = when {
            e.status == 401 -> stopped(Interruption.SIGN_IN_NEEDED)
            else -> answered(e) ?: refused("CORE_UNAVAILABLE", e.problem?.traceId)
        }

        // Watches the workspace until it says what became of the file sent at [sentAt].
        private suspend fun settled(
            core: UserClient,
            into: String,
            sentAt: Long
        ): ImportState {
            keep = null
            publish(stopped(Interruption.UNKNOWN))
            sync.request()
            var new = 0
            var told = false
            while (true) {
                val status = try {
                    status(core, into)
                } catch (_: Exception) {
                    // Offline, signed out for a while, a gateway: asked again.
                    ensureRunning()
                    Status.UNKNOWN
                }
                when (status) {
                    Status.NEW -> {
                        if (!lasts(sentAt, time.now())) return refused("IMPORT_NEVER_ARRIVED")
                        // Told, and watched still: another try may be made meanwhile.
                        if (++new >= READS_AS_NEW && !told) {
                            told = true
                            publish(refused("IMPORT_NOT_FINISHED"))
                        }
                    }

                    Status.IMPORTING -> {
                        new = 0
                        if (told) {
                            told = false
                            publish(stopped(Interruption.UNKNOWN))
                            sync.request()
                        }
                    }

                    Status.OVER -> return done()

                    Status.GONE -> return refused("WORKSPACE_NOT_FOUND")

                    Status.UNKNOWN -> Unit
                }
                delay(pause)
            }
        }

        private suspend fun ensureRunning() = currentCoroutineContext().ensureActive()

        // A run cancelled by a sign-out writes nothing over what the sign-out left.
        private suspend fun publish(next: ImportState) {
            val job = currentCoroutineContext()
            current.update { if (job.isActive) next else it }
        }

        private fun done(
            accounts: Int? = null,
            categories: Int? = null,
            operations: Int? = null
        ) = ImportState.Done(WorkspaceId(checkNotNull(workspace)), accounts, categories, operations)

        private fun refused(
            code: String,
            traceId: String? = null,
            fields: Set<String> = emptySet()
        ) = ImportState.Refused(id, Refusal(code, fields, traceId))

        private fun stopped(why: Interruption) = ImportState.Stopped(id, why)
    }
}

private val NOTHING_IMPORTED = setOf(
    "CORE_UNAVAILABLE",
    "REALM_UNREACHABLE",
    "EXCHANGE_MISCONFIGURED",
    "CORE_TOKEN_REJECTED",
    "CONTRACT_VIOLATION",
)
