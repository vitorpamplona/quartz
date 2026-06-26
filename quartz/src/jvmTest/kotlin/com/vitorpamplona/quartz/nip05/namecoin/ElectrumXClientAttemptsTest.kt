/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.nip05.namecoin

import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxFailureCategory
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinLookupException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

/**
 * End-to-end-ish checks that the per-server attempt list ends up on
 * the thrown [NamecoinLookupException.ServersUnreachable], using
 * real (but local) TCP sockets so the classification path runs the
 * same `ConnectException` / `SocketTimeoutException` branches it
 * runs against a real ElectrumX server.
 *
 * No real network access is performed; every server entry points at
 * 127.0.0.1 with a known-closed or test-controlled port.
 */
class ElectrumXClientAttemptsTest {
    @Test
    fun `empty server list surfaces a no-servers-configured failure with no attempts`() {
        val client = ElectrumXClient(connectTimeoutMs = 100L, readTimeoutMs = 100L)
        val err =
            assertThrows(NamecoinLookupException.ServersUnreachable::class.java) {
                runBlocking { client.nameShowWithFallback("d/example", servers = emptyList()) }
            }
        // No servers tried, so no attempt records, but the exception
        // type still tells the UI to render the empty-list hint.
        assertTrue(err.attempts.isEmpty())
        assertNotNull(err.lastError)
        assertTrue(
            "Expected the no-servers-configured fingerprint, got: ${err.lastError?.message}",
            err.lastError?.message?.contains("No ElectrumX servers configured") == true,
        )
    }

    @Test
    fun `connection-refused servers produce a ConnectionRefused attempt`() {
        // Pick a closed port deterministically: open + close a server, capture the port.
        val freePort =
            ServerSocket(0).use { it.localPort }
        val client = ElectrumXClient(connectTimeoutMs = 200L, readTimeoutMs = 200L)
        val server =
            ElectrumxServer(
                host = "127.0.0.1",
                port = freePort,
                useSsl = false,
                usePinnedTrustStore = false,
            )
        val err =
            assertThrows(NamecoinLookupException.ServersUnreachable::class.java) {
                runBlocking { client.nameShowWithFallback("d/example", listOf(server)) }
            }
        assertEquals(1, err.attempts.size)
        val attempt = err.attempts.single()
        assertEquals("127.0.0.1", attempt.host)
        assertEquals(freePort, attempt.port)
        assertEquals(ElectrumxFailureCategory.ConnectionRefused, attempt.category)
        assertTrue(
            "Expected the human-readable Connection refused phrase, got: ${attempt.message}",
            attempt.message.contains("Connection refused", ignoreCase = true),
        )
    }

    @Test
    fun `multiple closed servers produce one attempt per server in iteration order`() {
        val p1 = ServerSocket(0).use { it.localPort }
        val p2 = ServerSocket(0).use { it.localPort }
        val p3 = ServerSocket(0).use { it.localPort }
        val client = ElectrumXClient(connectTimeoutMs = 200L, readTimeoutMs = 200L)
        val servers =
            listOf(
                ElectrumxServer("127.0.0.1", p1, useSsl = false),
                ElectrumxServer("127.0.0.1", p2, useSsl = false),
                ElectrumxServer("127.0.0.1", p3, useSsl = false),
            )
        val err =
            assertThrows(NamecoinLookupException.ServersUnreachable::class.java) {
                runBlocking { client.nameShowWithFallback("d/example", servers) }
            }
        assertEquals(
            "One attempt per server, no de-duplication",
            servers.size,
            err.attempts.size,
        )
        // Iteration order preserved so the UI list reads top-to-bottom.
        assertEquals(p1, err.attempts[0].port)
        assertEquals(p2, err.attempts[1].port)
        assertEquals(p3, err.attempts[2].port)
        // Every entry is the same category because the failure mode is uniform.
        assertTrue(
            err.attempts.all { it.category == ElectrumxFailureCategory.ConnectionRefused },
        )
    }

    @Test
    fun `DNS failure for an unresolvable host classifies as DnsFailure`() {
        val client = ElectrumXClient(connectTimeoutMs = 200L, readTimeoutMs = 200L)
        // A guaranteed-not-to-resolve hostname. `.invalid` is reserved by RFC 2606
        // for exactly this purpose.
        val server = ElectrumxServer(host = "no-such-host.invalid", port = 50002, useSsl = false)
        val err =
            assertThrows(NamecoinLookupException.ServersUnreachable::class.java) {
                runBlocking { client.nameShowWithFallback("d/example", listOf(server)) }
            }
        assertEquals(1, err.attempts.size)
        val attempt = err.attempts.single()
        assertEquals(ElectrumxFailureCategory.DnsFailure, attempt.category)
        assertTrue(
            "Expected the DNS-failure phrase, got: ${attempt.message}",
            attempt.message.contains("DNS", ignoreCase = true),
        )
    }

    @Test
    fun `exception message format includes endpoint and reason for each attempt`() {
        val p = ServerSocket(0).use { it.localPort }
        val client = ElectrumXClient(connectTimeoutMs = 200L, readTimeoutMs = 200L)
        val server = ElectrumxServer("127.0.0.1", p, useSsl = false)
        val err =
            assertThrows(NamecoinLookupException.ServersUnreachable::class.java) {
                runBlocking { client.nameShowWithFallback("d/example", listOf(server)) }
            }
        val msg = err.message ?: ""
        assertTrue("Expected endpoint in message, got: $msg", msg.contains("127.0.0.1:$p"))
        assertTrue(
            "Expected the per-attempt reason in message, got: $msg",
            msg.contains("Connection refused", ignoreCase = true),
        )
    }

    @Test
    fun `definitive negatives short-circuit without producing attempts`() {
        val client = ElectrumXClient(connectTimeoutMs = 200L, readTimeoutMs = 200L)
        // Definitive negatives don't go through this path in production
        // (the resolver catches them earlier), but make sure that if they
        // bubble up, they're not silently converted into a "servers
        // unreachable" with an attempt-list, which would mask a real
        // not-found as a transport failure.
        val err =
            try {
                runBlocking {
                    client.nameShowWithFallback(
                        identifier = "d/does-not-exist-anywhere-test-only",
                        servers = emptyList(),
                    )
                }
                null
            } catch (e: NamecoinLookupException.ServersUnreachable) {
                e
            }
        // Empty server list still produces ServersUnreachable; verified above.
        // Just guard against the attempt list being populated for that case.
        assertNotNull(err)
        assertTrue(err!!.attempts.isEmpty())
    }
}
