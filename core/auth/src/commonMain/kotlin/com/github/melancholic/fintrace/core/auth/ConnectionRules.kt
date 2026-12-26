package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.ConnectionSettings

// No user info, query or fragment: none has a place in either address.
private val ADDRESS =
    Regex("""(https?)://([a-z0-9.-]+|\[[0-9a-f:.]+])(:\d{1,5})?(/[^\s?#\\]*)?""", RegexOption.IGNORE_CASE)

// The host machine as an emulator sees it, where the local stack runs.
private const val LOCAL_HOST = "10.0.2.2"

internal fun isAllowedAddress(url: String, localHttp: Boolean): Boolean {
    val (scheme, host) = ADDRESS.matchEntire(url)?.destructured ?: return false
    return scheme.equals("https", ignoreCase = true) || (localHttp && host == LOCAL_HOST)
}

// Throws IllegalArgumentException naming the field at fault, never quoting it.
internal fun checked(settings: ConnectionSettings, localHttp: Boolean): ConnectionSettings {
    fun address(value: String, field: String): String {
        val url = value.trim().trimEnd('/')
        require(isAllowedAddress(url, localHttp)) { field }
        // A phone's keyboard may capitalise the start, and the realm names itself in lower case.
        val authority = url.indexOf('/', url.indexOf("//") + 2).let { if (it < 0) url.length else it }
        return url.substring(0, authority).lowercase() + url.substring(authority)
    }

    fun header(value: String?, field: String): String? {
        val text = value?.trim().orEmpty()
        require(text.all { it in ' '..'~' }) { field }
        return text.ifEmpty { null }
    }

    val id = header(settings.accessClientId, "accessClientId")
    val secret = header(settings.accessClientSecret, "accessClientSecret")
    require(id != null || secret == null) { "accessClientId" }
    require(secret != null || id == null) { "accessClientSecret" }
    return ConnectionSettings(address(settings.baseUrl, "baseUrl"), address(settings.issuer, "issuer"), id, secret)
}
