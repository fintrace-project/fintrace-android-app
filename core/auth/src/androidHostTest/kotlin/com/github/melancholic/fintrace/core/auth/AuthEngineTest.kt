package com.github.melancholic.fintrace.core.auth

import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class AuthEngineTest {
    // Answers the first request and keeps the connection; every later one is read and cut off without an answer.
    private class CuttingServer : AutoCloseable {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}/token"
        val bodies: MutableList<String> = Collections.synchronizedList(mutableListOf())

        init {
            thread(isDaemon = true) {
                while (true) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { serve(socket) } }
                }
            }
        }

        private fun serve(socket: Socket) = socket.use {
            val input = BufferedInputStream(it.getInputStream())
            while (true) {
                val body = input.request() ?: return@use
                bodies += body
                if (bodies.size > 1) return@use
                val json = """{"access_token":"a","expires_in":300}"""
                it.getOutputStream().write(
                    "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${json.length}\r\n\r\n$json"
                        .encodeToByteArray(),
                )
                it.getOutputStream().flush()
            }
        }

        private fun InputStream.line(): String? {
            val line = StringBuilder()
            while (true) {
                when (val next = read()) {
                    -1 -> return null
                    '\n'.code -> return line.toString().trimEnd('\r')
                    else -> line.append(next.toChar())
                }
            }
        }

        private fun InputStream.request(): String? {
            var length = 0
            while (true) {
                val line = line() ?: return null
                if (line.isEmpty()) break
                if (line.startsWith("Content-Length:", ignoreCase = true)) length = line.substringAfter(':').trim().toInt()
            }
            return readNBytes(length).decodeToString()
        }

        override fun close() = server.close()
    }

    @Test
    fun `a refresh token is sent once when the kept connection is cut`() = runBlocking {
        CuttingServer().use { server ->
            val realm = Realm(authEngine(), localHttp = true)
            realm.refresh(server.url, "first")

            assertFailsWith<RealmUnreachable> { realm.refresh(server.url, "once") }

            assertEquals(1, server.bodies.count { "refresh_token=once" in it })
        }
    }

    // Answers each connection's first request and cuts the next: an idle connection the server has closed.
    private class ForgetfulServer : AutoCloseable {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}/token"

        init {
            thread(isDaemon = true) {
                while (true) {
                    val socket = runCatching { server.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { runCatching { serve(socket) } }
                }
            }
        }

        private fun serve(socket: Socket) = socket.use {
            val input = it.getInputStream().bufferedReader()
            input.skipRequest()
            val json = """{"access_token":"a","expires_in":300}"""
            it.getOutputStream().write(
                "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${json.length}\r\n\r\n$json"
                    .encodeToByteArray(),
            )
            it.getOutputStream().flush()
            input.read()
        }

        private fun BufferedReader.skipRequest() {
            val length = generateSequence { readLine().takeUnless { it.isNullOrEmpty() } }.toList()
                .first { it.startsWith("Content-Length:", ignoreCase = true) }.substringAfter(':').trim().toInt()
            repeat(length) { read() }
        }

        override fun close() = server.close()
    }

    @Test
    fun `a connection kept by an earlier request, its own or the sync's, is not used`() = runBlocking {
        ForgetfulServer().use { server ->
            Realm(OkHttp.create(), localHttp = true).refresh(server.url, "sync")
            val realm = Realm(authEngine(), localHttp = true)

            repeat(2) { assertEquals("a", realm.refresh(server.url, "own").accessToken) }
        }
    }
}
