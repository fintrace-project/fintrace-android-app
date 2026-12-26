package com.github.melancholic.fintrace.core.auth

import com.github.melancholic.fintrace.core.domain.ConnectionSettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ConnectionRulesTest {
    private fun settings(
        baseUrl: String = "https://api.example",
        issuer: String = "https://sign-in.example/realms/some",
        id: String? = null,
        secret: String? = null,
    ) = ConnectionSettings(baseUrl, issuer, id, secret)

    private fun faultOf(settings: ConnectionSettings, localHttp: Boolean = false) =
        assertFailsWith<IllegalArgumentException> { checked(settings, localHttp) }.message

    @Test
    fun `https alone, and the local stack in a debug build`() {
        assertTrue(isAllowedAddress("https://api.example:8443/base", localHttp = false))
        assertTrue(isAllowedAddress("http://10.0.2.2:8100", localHttp = true))
        assertFalse(isAllowedAddress("http://10.0.2.2:8100", localHttp = false))
        listOf(
            "http://api.example",
            "http://10.0.2.2.example",
            "http://10.0.2.20",
            "http://10.0.2.2@example",
            "https://user@api.example",
            "https://api.example?x=1",
            "https://api.example#x",
            "api.example",
            "ftp://api.example",
            "https://",
            "",
        ).forEach { assertFalse(isAllowedAddress(it, localHttp = true), it) }
    }

    @Test
    fun `what was typed is trimmed, and its scheme and host are lower case`() {
        val kept = checked(settings(" Https://API.example/ ", "https://Sign-In.example/realms/Some/", " ", ""), false)

        assertEquals("https://api.example", kept.baseUrl)
        assertEquals("https://sign-in.example/realms/Some", kept.issuer)
        assertNull(kept.accessClientId)
        assertNull(kept.accessClientSecret)
    }

    @Test
    fun `the field at fault is named, and its value is not`() {
        assertEquals("baseUrl", faultOf(settings(baseUrl = "http://api.example")))
        assertEquals("issuer", faultOf(settings(issuer = "nonsense")))
        assertEquals("accessClientSecret", faultOf(settings(id = "id", secret = "two\nlines")))
        assertEquals("accessClientSecret", faultOf(settings(id = "id")))
        assertEquals("accessClientId", faultOf(settings(secret = "s")))
    }
}
