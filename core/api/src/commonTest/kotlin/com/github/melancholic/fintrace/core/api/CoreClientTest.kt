package com.github.melancholic.fintrace.core.api

import com.github.melancholic.fintrace.core.api.contract.AccountFeedItemDTO
import com.github.melancholic.fintrace.core.api.contract.CreateOperationRequest
import com.github.melancholic.fintrace.core.api.contract.FeedItemType
import com.github.melancholic.fintrace.core.api.contract.OperationKind
import com.github.melancholic.fintrace.core.api.contract.TransferSide
import com.github.melancholic.fintrace.core.api.contract.WorkspaceFeedItemDTO
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

private const val OPERATION = """{"cursor":"c1","id":"o1","accountId":"a1","currency":"EUR","categoryId":"k1",
    "kind":"EXPENSE","amount":12.3400,"occurredAt":"2026-12-24T10:15:30+02:00",
    "recordedAt":"2026-12-24T08:15:31.123456Z","comment":null,"type":"OPERATION","addedLater":1}"""

private const val LEGS = """"source":{"operationId":"o2","accountId":"a1","currency":"EUR","amount":100},
    "target":{"operationId":"o3","accountId":"a2","currency":"USD","amount":104.5},"rate":1.045000"""

private const val TRANSFER_HEAD = """"cursor":"c2","id":"t1","occurredAt":"2026-12-23T09:00:00+02:00",
    "recordedAt":"2026-12-23T07:00:00Z","type":"TRANSFER""""

private const val ANCHOR = """{"cursor":"c3","id":"b1","value":500,"occurredAt":"2026-12-22T09:00:00+02:00",
    "recordedAt":"2026-12-22T07:00:00Z","type":"BALANCE_ANCHOR"}"""

private const val DIFFERENCE = """{"cursor":"c4","anchorId":"b1","amount":-0.5,
    "occurredAt":"2026-12-22T09:00:00+02:00","type":"DIFFERENCE"}"""

private fun page(vararg items: String) = """{"items":[${items.joinToString()}],"page":{"older":"next","newer":null}}"""

class CoreClientTest {
    private val requests = mutableListOf<HttpRequestData>()

    private fun client(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        contentType: String = "application/json",
        token: String? = "token-1",
    ) = CoreClient(
        baseUrl = "http://core.test/",
        engine = MockEngine { request ->
            requests += request
            respond(body, status, headersOf(HttpHeaders.ContentType, contentType))
        },
        token = { token },
    )

    @Test
    fun `a page of the workspace feed reads each item by its type`() = runTest {
        val transfer = """{$TRANSFER_HEAD,$LEGS}"""

        val page = client(page(OPERATION, transfer)).workspaces.getWorkspaceFeed("w1").bodyOrThrow()

        val operation = assertIs<WorkspaceFeedItemDTO.Operation>(page.items[0]).item
        assertEquals(123_400, operation.amount.toTenThousandths())
        assertEquals("2026-12-24T10:15:30+02:00", operation.occurredAt.toString())
        assertEquals(FeedItemType.OPERATION, operation.type)
        val moved = assertIs<WorkspaceFeedItemDTO.Transfer>(page.items[1]).item
        assertEquals("1.045000", moved.rate.toString())
        assertEquals("next", page.page.older)
        assertEquals("/api/v1/workspaces/w1/feed", requests.single().url.encodedPath)
    }

    @Test
    fun `a page of an account feed reads all four types`() = runTest {
        val transfer = """{$TRANSFER_HEAD,$LEGS,"side":"SOURCE","amount":-100}"""

        val items = client(page(OPERATION, transfer, ANCHOR, DIFFERENCE))
            .accounts.getAccountFeed("w1", "a1").bodyOrThrow().items

        assertEquals("o1", assertIs<AccountFeedItemDTO.Operation>(items[0]).item.id)
        assertEquals(TransferSide.SOURCE, assertIs<AccountFeedItemDTO.Transfer>(items[1]).item.side)
        assertEquals("500", assertIs<AccountFeedItemDTO.BalanceAnchor>(items[2]).item.value.toString())
        assertEquals("-0.5", assertIs<AccountFeedItemDTO.Difference>(items[3]).item.amount.toString())
    }

    @Test
    fun `an unknown feed item type fails by name`() = runTest {
        val failure = assertFailsWith<Exception> {
            client(page(OPERATION, """{"cursor":"c9","type":"PLANNED"}"""))
                .workspaces.getWorkspaceFeed("w1").bodyOrThrow()
        }

        val cause = generateSequence<Throwable>(failure) { it.cause }.first { it is SerializationException }
        assertContains(cause.message.orEmpty(), "Unknown feed item type: PLANNED")
    }

    @Test
    fun `a type of the other feed is unknown too`() = runTest {
        val failure = assertFailsWith<Exception> {
            client(page(ANCHOR)).workspaces.getWorkspaceFeed("w1").bodyOrThrow()
        }

        val cause = generateSequence<Throwable>(failure) { it.cause }.first { it is SerializationException }
        assertContains(cause.message.orEmpty(), "Unknown feed item type: BALANCE_ANCHOR")
    }

    @Test
    fun `a create request carries exact digits and leaves out what was not given`() = runTest {
        val created = """{"id":"o1","workspaceId":"w1","accountId":"a1","amount":90071992547409.9301,
            "occurredAt":"2026-12-24T10:15:00+02:00","recordedAt":"2026-12-24T08:15:00Z","kind":"EXPENSE"}"""

        val answer = client(created, HttpStatusCode.Created).operations.createNewOperation(
            "w1",
            CreateOperationRequest(
                amount = Decimal.ofTenThousandths(900_719_925_474_099_301),
                occurredAt = OffsetTimestamp.parse("2026-12-24T10:15:00+02:00"),
                kind = OperationKind.EXPENSE,
                accountId = "a1",
            ),
        ).bodyOrThrow()

        val request = requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("http://core.test/api/v1/workspaces/w1/operations", request.url.toString())
        assertEquals("Bearer token-1", request.headers[HttpHeaders.Authorization])
        assertEquals(
            """{"amount":90071992547409.9301,"occurredAt":"2026-12-24T10:15:00+02:00",""" +
                """"kind":"EXPENSE","accountId":"a1"}""",
            request.body.toByteArray().decodeToString(),
        )
        assertEquals("90071992547409.9301", answer.amount.toString())
    }

    @Test
    fun `an offset in a query keeps its plus sign`() = runTest {
        client(page()).workspaces
            .getWorkspaceFeed("w1", from = OffsetTimestamp.parse("2026-12-01T00:00:00+02:00"))
            .bodyOrThrow()

        assertContains(requests.single().url.toString(), "from=2026-12-01T00%3A00%3A00%2B02%3A00")
    }

    @Test
    fun `without a token no authorization is sent`() = runTest {
        client(page(), token = null).workspaces.getWorkspaceFeed("w1").bodyOrThrow()

        assertEquals(null, requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `a problem of Core is read with its status and code`() = runTest {
        val problem = """{"title":"Conflict","status":409,"detail":"The id is taken","code":"ADDED_LATER",
            "errors":[{"field":"id","message":"taken"}]}"""

        val refusal = assertFailsWith<CoreRefusal> {
            client(problem, HttpStatusCode.Conflict, "application/problem+json")
                .operations.cancelOperation("w1", "o1").bodyOrThrow()
        }

        assertEquals(409, refusal.status)
        assertEquals("ADDED_LATER", refusal.problem.code)
        assertEquals("id", refusal.problem.errors.single().field)
    }

    @Test
    fun `an HTML 403 is not an answer of Core`() = runTest {
        val failure = assertFailsWith<ForeignAnswer> {
            client("<html>Access denied</html>", HttpStatusCode.Forbidden, "text/html")
                .workspaces.getWorkspaces().bodyOrThrow()
        }

        assertEquals(403, failure.status)
    }

    @Test
    fun `an error without a code is not an answer of Core`() = runTest {
        listOf(
            "application/problem+json" to """{"status":502,"title":"Bad gateway"}""",
            "application/problem+json" to "truncated {",
            "application/json" to """{"code":"NOT_FOUND"}""",
        ).forEach { (contentType, body) ->
            val failure = assertFailsWith<ForeignAnswer>(body) {
                client(body, HttpStatusCode.BadGateway, contentType)
                    .workspaces.getWorkspaces().bodyOrThrow()
            }
            assertEquals(502, failure.status)
        }
    }

    @Test
    fun `a sign-in page or a redirect is not taken for success`() = runTest {
        listOf(HttpStatusCode.OK, HttpStatusCode.Found).forEach { status ->
            assertFailsWith<ForeignAnswer> {
                client("<html>Sign in</html>", status, "text/html")
                    .operations.cancelOperation("w1", "o1").bodyOrThrow()
            }
        }
    }

    @Test
    fun `an empty 204 is success`() = runTest {
        client("", HttpStatusCode.NoContent, "text/plain").operations.cancelOperation("w1", "o1").bodyOrThrow()
    }
}
