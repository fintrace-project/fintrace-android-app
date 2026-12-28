package com.github.melancholic.fintrace.core.api

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.HttpTimeoutCapability
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.toByteArray
import io.ktor.utils.io.writer
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.IOException
import kotlinx.io.RawSource
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val JOB = """{"id":"j1","status":"SUCCEEDED","accounts":3,"categories":24,"operations":1250,
    "diagnostics":[{"code":"ADDED_LATER"}],"problems":[]}"""

// Gives [size] bytes a piece at a time, and remembers the largest piece asked for.
private class Zeros(
    private val size: Long
) : RawSource {
    var given = 0L
        private set
    var largest = 0L
        private set
    var closed = false
        private set

    override fun readAtMostTo(sink: Buffer, byteCount: Long): Long {
        largest = maxOf(largest, byteCount)
        if (given == size) return -1
        val count = minOf(byteCount, size - given)
        sink.write(ByteArray(count.toInt()))
        given += count
        return count
    }

    override fun close() {
        closed = true
    }
}

// As a real engine reads it, a body that fails closing the channel with its cause: the mock's own reader hangs.
@OptIn(DelicateCoroutinesApi::class)
private suspend fun sent(body: OutgoingContent) =
    GlobalScope.writer { (body as OutgoingContent.WriteChannelContent).writeTo(channel) }.channel.toByteArray()

class ImportUploadTest {
    private val requests = mutableListOf<HttpRequestData>()
    private var body = ""

    private fun client(
        answer: String = JOB,
        status: HttpStatusCode = HttpStatusCode.OK,
        type: String = "application/json",
    ) = CoreClient(
        "http://core.test/",
        MockEngine { request ->
            requests += request
            body = sent(request.body).decodeToString()
            respond(answer, status, headersOf(HttpHeaders.ContentType, type))
        },
        token = { "token-1" },
    )

    private fun upload(content: String = "SQLite", limit: Long = 1024) =
        ImportUpload({ Buffer().apply { write(content.encodeToByteArray()) } }, "Europe/Helsinki", limit)

    @Test
    fun `the file and the zone go as parts, under a name that is not the file's`() = runTest {
        val upload = upload()

        val job = client().import("w1", upload)

        assertEquals(ImportJob(false, 3, 24, 1250), job)
        assertTrue(upload.sent)
        val request = requests.single()
        assertEquals("http://core.test/api/v1/workspaces/w1/import", request.url.toString())
        assertEquals("Bearer token-1", request.headers[HttpHeaders.Authorization])
        assertContains(body, "name=\"timeZone\"\r\n\r\nEurope/Helsinki\r\n")
        assertContains(body, "name=\"file\"; filename=\"history.mok\"")
        assertContains(body, "\r\n\r\nSQLite\r\n--")
        assertTrue(body.endsWith("--\r\n"))
    }

    @Test
    fun `the call waits longer than the route's six minutes`() = runTest {
        client().import("w1", upload())

        val timeout = requests.single().getCapabilityOrNull(HttpTimeoutCapability)!!
        assertEquals(420_000, timeout.requestTimeoutMillis)
        assertEquals(420_000, timeout.socketTimeoutMillis)
    }

    @Test
    fun `a file is read in pieces, and cut where it passes the limit`() = runTest {
        val source = Zeros(1_000_000)
        val upload = ImportUpload({ source }, "UTC", limit = 200_000)

        assertFails { client().import("w1", upload) }

        assertTrue(upload.tooLarge)
        assertFalse(upload.sent)
        assertTrue(source.closed)
        assertTrue(source.largest <= 64 * 1024)
        assertTrue(source.given < 300_000, "${source.given}")
    }

    @Test
    fun `a file that stops being readable is told apart`() = runTest {
        val upload = ImportUpload(
            {
                object : RawSource {
                    override fun readAtMostTo(sink: Buffer, byteCount: Long): Long = error("the permission is gone")

                    override fun close() = Unit
                }
            },
            "UTC",
            limit = 1024,
        )

        assertFails { client().import("w1", upload) }

        assertTrue(upload.unreadable)
        assertFalse(upload.sent)
    }

    @Test
    fun `a refused job is a job, whatever its status`() = runTest {
        val refused = """{"status":"FAILED","accounts":0,"categories":0,"operations":0,"problems":[{}]}"""

        for (status in listOf(HttpStatusCode.UnprocessableEntity, HttpStatusCode.OK)) {
            assertTrue(client(refused, status).import("w1", upload()).failed)
        }
    }

    @Test
    fun `a problem is a refusal or no verdict, as for any other call`() = runTest {
        val refusal = assertFailsWith<CoreRefusal> {
            client("""{"code":"INVALID_DUMP"}""", HttpStatusCode.UnprocessableEntity, "application/problem+json")
                .import("w1", upload())
        }
        assertEquals("INVALID_DUMP", refusal.problem.code)

        for (status in listOf(401, 403, 429, 502, 503, 504, 520, 524)) {
            val answer = assertFailsWith<NoVerdict> {
                client("""{"code":"X"}""", HttpStatusCode.fromValue(status), "application/problem+json").import("w1", upload())
            }
            assertEquals(status, answer.status)
        }
    }

    @Test
    fun `a page in place of the job is no verdict`() = runTest {
        assertFailsWith<NoVerdict> { client("<html>", type = "text/html").import("w1", upload()) }
        assertFailsWith<NoVerdict> { client("""{"items":[]}""").import("w1", upload()) }
    }

    // The server may act on the whole body before this side learns the last flush failed.
    @Test
    fun `a body whose closing line may have gone counts as sent`() = runTest {
        val upload = upload()
        val channel = ByteChannel(autoFlush = false)
        var flushes = 0
        val cut = object : ByteWriteChannel by channel {
            override suspend fun flush() {
                if (++flushes == 2) throw IOException("cut")
                channel.flush()
            }
        }

        assertFailsWith<IOException> { upload.writeTo(cut) }

        assertTrue(upload.sent)
    }
}
