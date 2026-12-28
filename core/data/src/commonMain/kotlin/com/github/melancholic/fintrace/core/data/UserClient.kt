package com.github.melancholic.fintrace.core.data

import com.github.melancholic.fintrace.core.api.CoreClient
import com.github.melancholic.fintrace.core.api.CoreRefusal
import com.github.melancholic.fintrace.core.api.NoVerdict
import com.github.melancholic.fintrace.core.domain.AccessTokens
import com.github.melancholic.fintrace.core.domain.Connection
import com.github.melancholic.fintrace.core.domain.Refusal
import com.github.melancholic.fintrace.core.domain.Session
import com.github.melancholic.fintrace.core.domain.SessionState
import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CancellationException

internal fun signedInUser(state: SessionState) = (state as? SessionState.SignedIn)?.user?.id

internal fun CoreRefusal.refusal() = Refusal(problem.code, problem.errors.map { it.field }.toSet(), problem.traceId)

internal class SignInNeeded : IllegalStateException("A sign-in is needed")

// A client for what one user asked for, straight to the servers.
internal class UserClient(
    private val user: String,
    private val session: Session,
    private val tokens: AccessTokens,
    connection: Connection,
    engine: HttpClientEngine,
) : AutoCloseable {
    private var sent: String? = null
    private val core = connection.settings.value.let { settings ->
        val access = listOfNotNull(
            settings.accessClientId?.let { "CF-Access-Client-Id" to it },
            settings.accessClientSecret?.let { "CF-Access-Client-Secret" to it },
        ).toMap()
        CoreClient(settings.baseUrl, engine, access, token = ::token)
    }

    private suspend fun token(): String {
        val token = tokens.current()
        // Another user's token must not carry what this user asked for.
        if (signedInUser(session.state.value) != user) throw CancellationException("Another user")
        return (token ?: throw SignInNeeded()).also { sent = it }
    }

    // Sent a second time after a 401, with a renewed token.
    suspend fun <T> call(request: suspend CoreClient.() -> T): T = try {
        once(request)
    } catch (e: NoVerdict) {
        if (e.status != 401 || sent == null) throw e
        core.request()
    }

    // Never sent twice: a 401 only has the token renewed for what comes next.
    suspend fun <T> once(request: suspend CoreClient.() -> T): T = try {
        core.request()
    } catch (e: NoVerdict) {
        val used = sent
        if (e.status == 401 && used != null) tokens.refused(used)
        throw e
    }

    override fun close() = core.close()
}
