package com.github.melancholic.fintrace.core.data

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import java.util.concurrent.CopyOnWriteArrayList

internal const val MOMENT = "2027-02-03T09:00:00+02:00"
private const val RECORDED = "2027-02-03T07:00:00Z"

internal fun operationJson(
    id: String,
    amount: String = "20",
    account: String = "card",
    category: String = "groceries",
    kind: String = "EXPENSE",
    at: String = MOMENT,
) = """{"cursor":"c","id":"$id","accountId":"$account","currency":"EUR","categoryId":"$category","kind":"$kind",
    "amount":$amount,"occurredAt":"$at","recordedAt":"$RECORDED","type":"OPERATION"}"""

internal fun transferJson(
    id: String,
    amount: String = "50",
    at: String = MOMENT
) = """{"cursor":"c","id":"$id","occurredAt":"$at","recordedAt":"$RECORDED","type":"TRANSFER","rate":1.000000,
    "source":{"operationId":"${id}s","accountId":"card","currency":"EUR","amount":$amount},
    "target":{"operationId":"${id}t","accountId":"cash","currency":"EUR","amount":$amount}}"""

internal class FakeWorkspace(
    val id: String,
    var status: String = "ACTIVE",
    var version: Int = 1,
    var touchedAt: String? = null,
) {
    // Rows of two workspaces never share an id.
    private val prefix = if (id == "w1") "" else "$id-"
    var accounts = listOf("card" to "Card", "cash" to "Cash")
    var balances = mapOf("card" to "500", "cash" to "100.5")
    var rootCode = "\"EXPENSE_ROOT\""
    var categoryKind = "EXPENSE"

    // With the feed these come to the balances above, as Core's own would.
    var anchors = mapOf("card" to listOf("n1" to "570"), "cash" to listOf("n2" to "50.5"))
    var feed = listOf(operationJson("o1"), transferJson("t1", at = "2027-02-02T09:00:00+02:00"))
    var total = "600.5"

    fun listed() = """{"id":"$id","name":"Personal","status":"$status","defaultCurrency":"EUR","version":$version,
        "createdAt":"$RECORDED","updatedAt":"$RECORDED","touchedAt":${touchedAt?.let { "\"$it\"" }}}"""

    private fun account(account: Pair<String, String>) =
        """{"id":"$prefix${account.first}","workspaceId":"$id","name":"${account.second}","currency":"EUR",
        "archived":false,"recordedAt":"$RECORDED"}"""

    private fun category(
        category: String,
        name: String,
        parent: String?,
        code: String
    ) = """{"id":"$prefix$category","workspaceId":"$id","name":"$name","kind":"$categoryKind","archived":false,
        "parentId":${parent?.let { "\"$prefix$it\"" }},"systemCode":$code,"recordedAt":"$RECORDED"}"""

    private fun own(json: String) = if (prefix.isEmpty()) {
        json
    } else {
        json.replace(Regex(""""(id|accountId|categoryId|operationId)":""""), "\"$1\":\"$prefix")
    }

    fun answer(path: List<String>, request: HttpRequestData): String? = when {
        path == listOf("accounts") -> {
            items(accounts.map(::account))
        }

        path == listOf("categories") -> {
            items(
                listOf(
                    category("root", "Expenses", null, rootCode),
                    category("groceries", "Groceries", "root", "null"),
                ),
            )
        }

        path.size == 3 && path[2] == "balance-anchors" -> {
            val account = path[1].removePrefix(prefix)
            items(
                anchors[account].orEmpty().map { (anchor, value) ->
                    """{"id":"$prefix$anchor","workspaceId":"$id","accountId":"${path[1]}","value":$value,
                    "difference":null,"occurredAt":"2027-02-01T09:00:00+02:00","recordedAt":"$RECORDED"}"""
                },
            )
        }

        path == listOf("feed") -> {
            val size = request.url.parameters["size"]!!.toInt()
            val from = request.url.parameters["older"]?.toInt() ?: 0
            val older = (from + size).takeIf { it < feed.size }?.let { "\"$it\"" }
            """{"items":[${feed.drop(from).take(size).joinToString { own(it) }}],"page":{"older":$older}}"""
        }

        path == listOf("statistics", "balances", "accounts") -> {
            val rows = balances.map { (account, balance) ->
                """{"accountId":"$prefix$account","currency":"EUR","balance":$balance}"""
            }
            """{"asOf":"${request.url.parameters["asOf"]}","balances":[${rows.joinToString()}]}"""
        }

        path == listOf("statistics", "balances", "currencies") -> {
            """{"asOf":"2027-02-03","totals":{"byCurrency":[{"currency":"EUR","total":$total}],"converted":null}}"""
        }

        else -> {
            null
        }
    }

    private fun items(items: List<String>) = """{"items":[${items.joinToString()}]}"""
}

internal class FakeCore {
    var user = USER
    val workspaces = mutableListOf(FakeWorkspace("w1"))
    val requests = CopyOnWriteArrayList<HttpRequestData>()

    // Answers in place of Core, when not null.
    var instead: (suspend MockRequestHandleScope.(Int, HttpRequestData) -> HttpResponseData?)? = null

    val paths get() = requests.map { it.url.encodedPath.removePrefix("/api/v1/") }

    fun workspace(id: String = "w1") = workspaces.first { it.id == id }

    // A write as it came, and as the test compares it: "POST w1/operations {…}".
    class Sent(
        val method: String,
        val path: String,
        val body: String,
        val token: String?
    ) {
        override fun toString() = "$method $path $body".trim()
    }

    // Writes alone; `requests` holds the rest.
    val sent = mutableListOf<Sent>()

    // The ids Core has: a create of one again is ID_TAKEN.
    val taken = mutableSetOf<String>()

    // Answers a write in place of Core when not null. `commit` is Core's own answer, the write done.
    var onWrite: (suspend MockRequestHandleScope.(sent: Sent, commit: () -> HttpResponseData) -> HttpResponseData?)? = null

    // Core's `Date`, on every answer.
    var date: String? = null

    val engine = MockEngine { request ->
        if (request.method != HttpMethod.Get) return@MockEngine write(request)
        requests += request
        instead?.invoke(this, requests.lastIndex, request) ?: answer(request)
    }

    private suspend fun MockRequestHandleScope.write(request: HttpRequestData): HttpResponseData {
        val write = Sent(
            request.method.value,
            request.url.encodedPath.removePrefix("/api/v1/workspaces/"),
            (request.body as? TextContent)?.text.orEmpty(),
            request.headers[HttpHeaders.Authorization],
        )
        sent += write
        val commit = { commit(write) }
        return onWrite?.invoke(this, write, commit) ?: commit()
    }

    private fun MockRequestHandleScope.commit(write: Sent): HttpResponseData {
        if (write.method == "DELETE" && !write.path.contains("/accounts/a") && !write.path.contains("/categories/")) {
            return respond("", HttpStatusCode.NoContent)
        }
        val id = Regex(""""(id|transferId)":"([^"]+)"""").find(write.body)?.groupValues?.get(2)
        if (id != null && !taken.add(id)) return refusal(409, "ID_TAKEN")
        return answered("""{"id":"$id"}""")
    }

    fun MockRequestHandleScope.answered(body: String) = respond(body, headers = headers("application/json"))

    fun MockRequestHandleScope.refusal(status: Int, code: String) =
        respond("""{"code":"$code"}""", HttpStatusCode.fromValue(status), headers("application/problem+json"))

    private fun headers(type: String) = Headers.build {
        append(HttpHeaders.ContentType, type)
        date?.let { append(HttpHeaders.Date, it) }
    }

    private fun MockRequestHandleScope.answer(request: HttpRequestData): HttpResponseData {
        val path = request.url.encodedPath.removePrefix("/api/v1/").split("/")
        val body = when {
            path == listOf("users", "current") -> {
                """{"id":"$user","username":"someone","createdAt":"$RECORDED"}"""
            }

            path == listOf("workspaces") -> {
                """{"items":[${workspaces.joinToString { it.listed() }}]}"""
            }

            else -> {
                workspaces.firstOrNull { it.id == path[1] }?.answer(path.drop(2), request)
            }
        }
        return if (body == null) {
            refusal(404, "NOT_FOUND")
        } else {
            answered(body)
        }
    }
}
