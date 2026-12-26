package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.NoVerdict
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import com.github.melancholic.fintrace.core.domain.SignInResult
import com.github.melancholic.fintrace.core.domain.User
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

// A token this close to its end is renewed before it is sent.
private val LEEWAY = 30.seconds

private val UNSET = ConnectionSettings("", "", null, null)

private val STORED = Json { ignoreUnknownKeys = true }

// A sign-in that ends without the user.
private class NotSignedIn(
    val result: SignInResult,
) : Exception()

/*
 * The one holder of the tokens. A refresh token works once (reuse 0): refreshes run one at a time, in this class's
 * own scope so that no caller can cancel one, and their answer is stored before it is used.
 */
internal class AuthSession(
    private val vault: Vault,
    private val realm: Realm,
    private val browser: Browser,
    private val engine: HttpClientEngine,
    private val scope: CoroutineScope,
    private val localHttp: Boolean,
    private val time: Clock = Clock.System,
) : Session,
    AccessTokens,
    Connection {
    // Guards everything below, and the vault's writes.
    private val lock = Mutex()
    private var record: StoredSession? = null

    // The record in memory is newer than the one in the vault.
    private var unsaved = false
    private var refreshing: Deferred<String?>? = null
    private val signingIn = Mutex()

    private val current = MutableStateFlow<SessionState>(SessionState.Starting)
    override val state = current.asStateFlow()
    private val connection = MutableStateFlow(UNSET)
    override val settings = connection.asStateFlow()

    private val loaded = scope.launch {
        lock.withLock {
            connection.value = load<StoredConnection>(CONNECTION)
                ?.let { ConnectionSettings(it.baseUrl, it.issuer, it.accessClientId, it.accessClientSecret) }
                ?: UNSET
            record = load<StoredSession>(SESSION)
            publish()
        }
    }

    private suspend inline fun <reified T> load(name: String): T? = try {
        vault.read(name)?.let { STORED.decodeFromString<T>(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun expired(session: StoredSession) = session.dead ||
        session.issuer != connection.value.issuer ||
        session.baseUrl != connection.value.baseUrl

    private fun publish() {
        current.value = record?.let {
            SessionState.SignedIn(User(it.userId, it.username, it.name, it.email), expired(it))
        } ?: SessionState.SignedOut
    }

    private suspend fun save() {
        if (!unsaved) return
        record?.let { vault.write(SESSION, STORED.encodeToString(it)) }
        unsaved = false
    }

    // For a change that must not fail its caller: it is written again before a token is next handed out.
    private suspend fun trySave() {
        try {
            save()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        }
    }

    private fun now() = time.now().epochSeconds

    override suspend fun current(): String? {
        loaded.join()
        val renewal = lock.withLock {
            val session = record?.takeUnless(::expired) ?: return null
            save()
            session.accessToken?.takeIf { session.expiresAt - now() > LEEWAY.inWholeSeconds }?.let { return it }
            refreshing?.takeUnless { it.isCompleted } ?: scope.async { refresh(session) }.also { refreshing = it }
        }
        return renewal.await()
    }

    private suspend fun refresh(used: StoredSession): String? {
        val grant =
            try {
                realm.refresh(used.tokenEndpoint, used.refreshToken)
            } catch (e: RealmRefused) {
                if (e.error != "invalid_grant") throw RealmUnreachable("The realm would not refresh")
                lock.withLock { if (record?.refreshToken == used.refreshToken) end() }
                return null
            }
        return lock.withLock {
            val session = record
            if (session == null) {
                // Signed out while the realm answered.
                grant.refreshToken?.let { revokeLater(used.revocationEndpoint, it) }
                return@withLock null
            }
            // Another sign-in has taken this one's place.
            if (session.refreshToken != used.refreshToken) return@withLock null
            record = session.copy(
                refreshToken = grant.refreshToken ?: session.refreshToken,
                accessToken = grant.accessToken,
                expiresAt = now() + grant.expiresIn,
            )
            unsaved = true
            save()
            grant.accessToken
        }
    }

    private suspend fun end() {
        record = record?.copy(refreshToken = "", accessToken = null, dead = true)
        unsaved = true
        publish()
        trySave()
    }

    override suspend fun refused(token: String) {
        loaded.join()
        lock.withLock {
            val session = record?.takeIf { it.accessToken == token } ?: return
            record = session.copy(accessToken = null)
            unsaved = true
            trySave()
        }
    }

    override suspend fun signIn(): SignInResult {
        // A second tap while the browser is open.
        if (!signingIn.tryLock()) return SignInResult.CANCELLED
        return try {
            loaded.join()
            authorize()
            SignInResult.DONE
        } catch (e: NotSignedIn) {
            e.result
        } catch (_: RealmUnreachable) {
            SignInResult.OFFLINE
        } catch (_: RealmRefused) {
            SignInResult.REFUSED
        } finally {
            signingIn.unlock()
        }
    }

    private suspend fun authorize() {
        val connection = settings.value.takeUnless { it == UNSET } ?: throw NotSignedIn(SignInResult.REFUSED)
        val endpoints = realm.discover(connection.issuer)
        val answer = browser.authorize(AuthorizationAsk(endpoints.authorization, endpoints.token))
        val code = when (answer) {
            is BrowserAnswer.Code -> answer
            BrowserAnswer.Cancelled -> throw NotSignedIn(SignInResult.CANCELLED)
            BrowserAnswer.Refused -> throw NotSignedIn(SignInResult.REFUSED)
        }
        val grant = realm.exchange(endpoints.token, code.code, code.verifier)
        var kept = false
        try {
            val refreshToken = grant.refreshToken ?: throw NotSignedIn(SignInResult.REFUSED)
            // Without offline access the sign-in would end with the realm's session, within the day.
            if ("offline_access" !in grant.scopes) throw NotSignedIn(SignInResult.REFUSED)
            val idToken = grant.idToken ?: throw NotSignedIn(SignInResult.REFUSED)
            if (!isIdTokenOf(idToken, connection.issuer, code.nonce, now())) throw NotSignedIn(SignInResult.REFUSED)
            val user = userOf(connection, grant.accessToken)
            keep(
                StoredSession(
                    userId = user.id,
                    username = user.username,
                    name = user.name,
                    email = user.email,
                    issuer = connection.issuer,
                    baseUrl = connection.baseUrl,
                    tokenEndpoint = endpoints.token,
                    revocationEndpoint = endpoints.revocation,
                    refreshToken = refreshToken,
                    accessToken = grant.accessToken,
                    expiresAt = now() + grant.expiresIn,
                ),
            )
            kept = true
        } finally {
            val unused = grant.refreshToken
            // A sign-in still at work may share the realm's session, which revoking would end.
            if (!kept && unused != null && record?.dead != false) revokeLater(endpoints.revocation, unused)
        }
    }

    private suspend fun userOf(connection: ConnectionSettings, token: String): User {
        val access = listOfNotNull(
            connection.accessClientId?.let { "CF-Access-Client-Id" to it },
            connection.accessClientSecret?.let { "CF-Access-Client-Secret" to it },
        ).toMap()
        return try {
            CoreClient(connection.baseUrl, engine, access, token = { token }).use { client ->
                val profile = client.users.getCurrentProfile().body()
                val name = listOfNotNull(profile.firstName, profile.lastName).joinToString(" ").ifBlank { null }
                User(profile.id, profile.username, name, profile.email)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoVerdict) {
            // A redirect or a 4xx is an answer about this sign-in; anything else may pass.
            val refused = e.status in 300..499 && e.status != 429
            throw NotSignedIn(if (refused) SignInResult.REFUSED else SignInResult.OFFLINE)
        } catch (_: CoreRefusal) {
            throw NotSignedIn(SignInResult.REFUSED)
        } catch (_: IOException) {
            throw NotSignedIn(SignInResult.OFFLINE)
        } catch (_: Exception) {
            throw NotSignedIn(SignInResult.REFUSED)
        }
    }

    // A cancelled caller would take a finished write for a failed one.
    private suspend fun keep(session: StoredSession) = withContext(NonCancellable) {
        lock.withLock {
            val before = record
            val wasUnsaved = unsaved
            record = session
            unsaved = true
            try {
                save()
            } catch (_: Exception) {
                record = before
                unsaved = wasUnsaved
                throw NotSignedIn(SignInResult.REFUSED)
            }
            publish()
        }
    }

    override suspend fun forget() = withContext(NonCancellable) {
        loaded.join()
        val gone = lock.withLock {
            val session = record
            // Should this throw, the next try still has the token to revoke.
            vault.delete(SESSION)
            record = null
            unsaved = false
            publish()
            session
        }
        if (gone != null && !gone.dead) revokeLater(gone.revocationEndpoint, gone.refreshToken)
    }

    // Best effort, and waited for by nobody: offline, signing out goes on.
    private fun revokeLater(endpoint: String, refreshToken: String) {
        scope.launch {
            try {
                realm.revoke(endpoint, refreshToken)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
    }

    override suspend fun change(settings: ConnectionSettings) {
        val changed = checked(settings, localHttp)
        loaded.join()
        lock.withLock {
            val stored = with(changed) { StoredConnection(baseUrl, issuer, accessClientId, accessClientSecret) }
            vault.write(CONNECTION, STORED.encodeToString(stored))
            connection.value = changed
            publish()
        }
    }
}
