package com.github.melancholic.fintrace.core.auth

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.io.encoding.Base64

private val URL_SAFE = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

// The claims alone: the token came straight from the token endpoint, so TLS vouches for it (OIDC Core 3.1.3.7).
internal fun isIdTokenOf(
    idToken: String,
    issuer: String,
    nonce: String,
    now: Long
): Boolean {
    val claims =
        try {
            val payload = idToken.split('.').getOrNull(1) ?: return false
            Json.parseToJsonElement(URL_SAFE.decode(payload).decodeToString()) as? JsonObject ?: return false
        } catch (_: IllegalArgumentException) {
            return false
        }
    val audience = claims["aud"].let { if (it is JsonArray) it.toList() else listOfNotNull(it) }
    return claims.text("iss") == issuer &&
        claims.text("nonce") == nonce &&
        audience.any { (it as? JsonPrimitive)?.content == CLIENT_ID } &&
        ((claims["exp"] as? JsonPrimitive)?.longOrNull ?: 0) > now
}
