package com.github.melancholic.fintrace.core.auth

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues

// AppAuth makes the state, the nonce and the S256 verifier, and refuses an answer with another state.
internal class AppAuthBrowser(
    private val context: Context,
) : Browser {
    override suspend fun authorize(ask: AuthorizationAsk): BrowserAnswer {
        val realm = AuthorizationServiceConfiguration(
            Uri.parse(ask.authorizationEndpoint),
            Uri.parse(ask.tokenEndpoint),
        )
        val request = AuthorizationRequest.Builder(realm, CLIENT_ID, ResponseTypeValues.CODE, Uri.parse(REDIRECT_URI))
            .setScope(SCOPE)
            // Another user than the browser remembers must be able to sign in.
            .setPrompt("login")
            .build()

        val answer = CompletableDeferred<Intent?>()
        AuthorizeActivity.pending?.complete(null)
        AuthorizeActivity.pending = answer
        val data =
            try {
                context.startActivity(
                    Intent(context, AuthorizeActivity::class.java)
                        .putExtra(AuthorizeActivity.REQUEST, request.jsonSerializeString())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                answer.await() ?: return BrowserAnswer.Cancelled
            } catch (_: ActivityNotFoundException) {
                return BrowserAnswer.Refused
            }

        val code = AuthorizationResponse.fromIntent(data)?.authorizationCode
        if (code != null) return BrowserAnswer.Code(code, request.codeVerifier!!, request.nonce!!)
        val error = AuthorizationException.fromIntent(data)
        val cancelled = error == AuthorizationException.GeneralErrors.USER_CANCELED_AUTH_FLOW ||
            error == AuthorizationException.GeneralErrors.PROGRAM_CANCELED_AUTH_FLOW
        return if (cancelled) BrowserAnswer.Cancelled else BrowserAnswer.Refused
    }
}
