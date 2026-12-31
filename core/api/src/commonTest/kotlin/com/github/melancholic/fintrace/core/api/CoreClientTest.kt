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
import io.ktor.http.headers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.SerializationException
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant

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

private const val PROBLEM_JSON = "application/problem+json"

private fun problem(code: String) = """{"title":"Problem","detail":"Refused","code":"$code","traceId":"tr-1",
    "errors":[{"field":"id","message":"taken"}]}"""

class CoreClientTest {
    private val requests = mutableListOf<HttpRequestData>()
    private val dates = mutableListOf<Instant>()

    private fun client(
        body: String,
        status: HttpStatusCode = HttpStatusCode.OK,
        contentType: String = "application/json",
        token: String? = "token-1",
        date: String? = null,
        extraHeaders: Map<String, String> = emptyMap(),
    ) = CoreClient(
        baseUrl = "http://core.test/",
        engine = MockEngine { request ->
            requests += request
            val headers = headers {
                append(HttpHeaders.ContentType, contentType)
                date?.let { append(HttpHeaders.Date, it) }
            }
            respond(body, status, headers)
        },
        extraHeaders = extraHeaders,
        onDate = dates::add,
        token = { token },
    )

    @Test
    fun `a page of the workspace feed reads each item by its type`() = runTest {
        val transfer = """{$TRANSFER_HEAD,$LEGS}"""

        val page = client(page(OPERATION, transfer)).workspaces.getWorkspaceFeed("w1").body()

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
            .accounts.getAccountFeed("w1", "a1").body().items

        assertEquals("o1", assertIs<AccountFeedItemDTO.Operation>(items[0]).item.id)
        assertEquals(TransferSide.SOURCE, assertIs<AccountFeedItemDTO.Transfer>(items[1]).item.side)
        assertEquals("500", assertIs<AccountFeedItemDTO.BalanceAnchor>(items[2]).item.value.toString())
        assertEquals("-0.5", assertIs<AccountFeedItemDTO.Difference>(items[3]).item.amount.toString())
    }

    @Test
    fun `an unknown feed item type fails by name`() = runTest {
        val failure = assertFailsWith<Exception> {
            client(page(OPERATION, """{"cursor":"c9","type":"PLANNED"}"""))
                .workspaces.getWorkspaceFeed("w1").body()
        }

        val cause = generateSequence<Throwable>(failure) { it.cause }.first { it is SerializationException }
        assertContains(cause.message.orEmpty(), "Unknown feed item type: PLANNED")
    }

    @Test
    fun `a type of the other feed is unknown too`() = runTest {
        val failure = assertFailsWith<Exception> {
            client(page(ANCHOR)).workspaces.getWorkspaceFeed("w1").body()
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
        ).body()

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
            .body()

        assertContains(requests.single().url.toString(), "from=2026-12-01T00%3A00%3A00%2B02%3A00")
    }

    @Test
    fun `without a token no authorization is sent`() = runTest {
        client(page(), token = null).workspaces.getWorkspaceFeed("w1").body()

        assertEquals(null, requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun `a 4xx with a code is a refusal, thrown even when the result is ignored`() = runTest {
        listOf(400, 404, 409).forEach { status ->
            val refusal = assertFailsWith<CoreRefusal> {
                client(problem("ADDED_LATER"), HttpStatusCode.fromValue(status), PROBLEM_JSON)
                    .operations.cancelOperation("w1", "o1")
            }

            assertEquals(status, refusal.status)
            assertEquals("ADDED_LATER", refusal.problem.code)
            assertEquals("tr-1", refusal.problem.traceId)
            assertEquals("id", refusal.problem.errors.single().field)
        }
    }

    @Test
    fun `no sign-in, a limit and a server's failure are no verdict, code or not`() = runTest {
        listOf(401 to "INVALID_TOKEN", 403 to "NOT_FOUND", 429 to "NOT_FOUND", 500 to "INTERNAL", 502 to "UPSTREAM_UNAVAILABLE")
            .forEach { (status, code) ->
                val answer = assertFailsWith<NoVerdict> {
                    client(problem(code), HttpStatusCode.fromValue(status), PROBLEM_JSON)
                        .operations.cancelOperation("w1", "o1")
                }

                assertEquals(status, answer.status)
                assertEquals(code, answer.problem?.code)
                assertEquals("tr-1", answer.problem?.traceId)
            }
    }

    @Test
    fun `an unknown route is no verdict on the write`() = runTest {
        val answer = assertFailsWith<NoVerdict> {
            client(problem("ROUTE_NOT_FOUND"), HttpStatusCode.NotFound, PROBLEM_JSON).operations.cancelOperation("w1", "o1")
        }

        assertTrue(answer.isUnknownRoute)
        assertEquals("tr-1", answer.problem?.traceId)
    }

    @Test
    fun `an error without a code of Core's problem is no verdict`() = runTest {
        listOf(
            PROBLEM_JSON to problem(" "),
            PROBLEM_JSON to """{"status":409,"title":"Conflict"}""",
            PROBLEM_JSON to """{"code":409}""",
            PROBLEM_JSON to "truncated {",
            "application/json" to """{"code":"NOT_FOUND"}""",
            "text/html" to "<html>Access denied</html>",
        ).forEach { (contentType, body) ->
            val answer = assertFailsWith<NoVerdict>(body) {
                client(body, HttpStatusCode.Conflict, contentType).workspaces.getWorkspaces()
            }
            assertEquals(409, answer.status)
        }
    }

    @Test
    fun `a refusal keeps its code when the rest is odd`() = runTest {
        listOf("null", """[{"field":"id","message":null}]""", """"none"""").forEach { errors ->
            val body = """{"code":"ID_TAKEN","title":"Conflict","detail":"Taken","traceId":"tr-1","errors":$errors}"""

            val refusal = assertFailsWith<CoreRefusal>(errors) {
                client(body, HttpStatusCode.Conflict, PROBLEM_JSON).operations.cancelOperation("w1", "o1")
            }

            assertEquals("ID_TAKEN", refusal.problem.code)
            assertEquals("Conflict", refusal.problem.title)
            assertEquals("Taken", refusal.problem.detail)
            assertEquals("tr-1", refusal.problem.traceId)
        }
    }

    @Test
    fun `a sign-in page or a redirect is not taken for success`() = runTest {
        listOf(HttpStatusCode.OK, HttpStatusCode.Found).forEach { status ->
            assertFailsWith<NoVerdict> {
                client("<html>Sign in</html>", status, "text/html").operations.cancelOperation("w1", "o1")
            }
        }
    }

    @Test
    fun `a malformed content type is no verdict`() = runTest {
        listOf(HttpStatusCode.OK, HttpStatusCode.NoContent, HttpStatusCode.Conflict).forEach { status ->
            val answer = assertFailsWith<NoVerdict> {
                client("{}", status, "garbage").operations.cancelOperation("w1", "o1")
            }
            assertEquals(status.value, answer.status)
        }
    }

    @Test
    fun `a body that does not decode leaves none of its values in the failure`() = runTest {
        val good = OPERATION
        listOf(
            good.replace("12.3400", "\"777.7777\""),
            good.replace("12.3400", "777secret"),
            good.replace("12.3400", "{\"v\":777}"),
            good.replace("\"comment\":null", "\"comment\":{\"v\":\"secret\"}"),
            good.replace("\"comment\":null", "\"comment\":\"secret\"").replace("12.3400", "777 777"),
            good.replace("2026-12-24T10:15:30+02:00", "2026-12-24T10:15:30"),
        ).map { page(it) }.plus(page(good.replace("\"comment\":null", "\"comment\":\"secret 777\"")).dropLast(40))
            .forEach { body ->
                val failure = assertFailsWith<Exception>(body) { client(body).workspaces.getWorkspaceFeed("w1").body() }

                generateSequence<Throwable>(failure) { it.cause }.forEach { cause ->
                    listOf("777", "secret", "2026-12", "12.34").forEach { value ->
                        assertFalse(value in cause.toString(), "$value in $cause")
                    }
                }
            }
    }

    @Test
    fun `an empty 204 is success`() = runTest {
        client("", HttpStatusCode.NoContent, "text/plain").operations.cancelOperation("w1", "o1").body()
    }

    @Test
    fun `the extra headers go with every request, beside the token`() = runTest {
        val client = client(page(), extraHeaders = mapOf("X-Service-Id" to "id-1", "X-Service-Secret" to "secret-1"))

        client.workspaces.getWorkspaceFeed("w1").body()
        client.accounts.getAccountFeed("w1", "a1").body()

        assertEquals(2, requests.size)
        requests.forEach {
            assertEquals("id-1", it.headers["X-Service-Id"])
            assertEquals("secret-1", it.headers["X-Service-Secret"])
            assertEquals("Bearer token-1", it.headers[HttpHeaders.Authorization])
        }
    }

    @Test
    fun `a header that cannot be sent is refused at once, by its name alone`() {
        listOf("secret-1\n", "secret-1\r\nX-Other: 1", "\u0000secret-1", "secret-1\t", "secret-1é", "секрет secret-1", "\u007Fsecret-1")
            .forEach { value ->
                val failure = assertFailsWith<IllegalArgumentException> {
                    client(page(), extraHeaders = mapOf("X-Service-Id" to "id-1", "X-Service-Secret" to value))
                }

                assertContains(failure.message.orEmpty(), "X-Service-Secret")
                assertFalse("secret-1" in failure.stackTraceToString())
            }
    }

    @Test
    fun `the date of Core's answer is heard`() = runTest {
        client(page(), date = "Wed, 03 Feb 2027 08:00:30 GMT").workspaces.getWorkspaceFeed("w1").body()

        assertEquals(listOf(Instant.parse("2027-02-03T08:00:30Z")), dates)
    }

    @Test
    fun `an answer that is not Core's or a date that is none tells no time`() = runTest {
        val date = "Wed, 03 Feb 2027 08:00:30 GMT"

        assertFailsWith<NoVerdict> {
            client("<html>Sign in</html>", contentType = "text/html", date = date).workspaces.getWorkspaces()
        }
        client(page(), date = "yesterday").workspaces.getWorkspaceFeed("w1").body()
        client(page()).workspaces.getWorkspaceFeed("w1").body()

        assertEquals(emptyList(), dates)
    }
}
