package com.github.melancholic.fintrace.core.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertIs
import kotlin.test.assertNull

private fun category(kind: String = "EXPENSE", systemCode: String = "null") =
    """{"id":"k1","workspaceId":"w1","name":"Groceries","kind":"$kind","archived":false,"systemCode":$systemCode,
        "recordedAt":"2027-02-03T10:00:00Z"}"""

private fun workspace(id: String, status: String) = """{"id":"$id","name":"Personal","status":"$status","defaultCurrency":"EUR","version":1,
        "createdAt":"2027-02-03T10:00:00Z","updatedAt":"2027-02-03T10:00:00Z"}"""

// What a Core released after this app may answer.
class LaterCoreTest {
    private fun client(body: String) = CoreClient(
        baseUrl = "http://core.test",
        engine = MockEngine { respond(body, headers = headersOf(HttpHeaders.ContentType, "application/json")) },
        token = { null },
    )

    @Test
    fun `a system code added later reads as none`() = runTest {
        val body = """{"items":[${category(systemCode = "\"SAVINGS_ROOT\"")}]}"""

        assertNull(client(body).categories.getAllCategories("w1").body().items.single().systemCode)
    }

    @Test
    fun `a kind added later is not read as anything else`() = runTest {
        val body = """{"items":[${category(kind = "LOAN")}]}"""

        assertFails { client(body).categories.getAllCategories("w1").body() }
    }

    @Test
    fun `a workspace whose status was added later costs the list only itself`() {
        val body = """{"items":[${workspace("w1", "FROZEN")},${workspace("w2", "ACTIVE")}]}"""

        val listed = listedWorkspaces(body)

        assertEquals("w1", assertIs<ListedWorkspace.Unreadable>(listed[0]).id)
        assertEquals("w2", assertIs<ListedWorkspace.Readable>(listed[1]).workspace.id)
    }
}
