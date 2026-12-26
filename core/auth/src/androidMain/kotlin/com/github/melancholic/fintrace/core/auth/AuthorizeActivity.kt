package com.github.melancholic.fintrace.core.auth

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import kotlinx.coroutines.CompletableDeferred
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationService

// Nothing to see: it waits for the browser's answer and hands it on.
internal class AuthorizeActivity : Activity() {
    private var service: AuthorizationService? = null
    private var waiting: CompletableDeferred<Intent?>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        waiting = pending
        val request = intent.getStringExtra(REQUEST)
        if (waiting == null || request == null) {
            // Android killed the app during the browser step: nobody waits, and the sign-in is started again.
            finish()
            return
        }
        if (savedInstanceState != null) return
        try {
            val appAuth = AuthorizationService(this).also { service = it }
            val browse = appAuth.getAuthorizationRequestIntent(AuthorizationRequest.jsonDeserialize(request))
            @Suppress("DEPRECATION")
            startActivityForResult(browse, 0)
        } catch (e: ActivityNotFoundException) {
            waiting?.completeExceptionally(e)
            finish()
        }
    }

    @Deprecated("A plain Activity has no other way to a result")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?
    ) {
        waiting?.complete(data)
        finish()
    }

    override fun onDestroy() {
        service?.dispose()
        if (isFinishing) waiting?.complete(null)
        super.onDestroy()
    }

    companion object {
        const val REQUEST = "request"
        var pending: CompletableDeferred<Intent?>? = null
    }
}
