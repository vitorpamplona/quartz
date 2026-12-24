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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin

import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Fetcher
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NamecoinNip05ResolverTest {
    private val alice = "a".repeat(64)

    /** Serves `d/testls`, whose `m` is [alice] with one relay. */
    private inner class FakeElectrumX : IElectrumXClient {
        val queried = mutableListOf<String>()

        override suspend fun nameShowWithFallback(
            identifier: String,
            servers: List<ElectrumxServer>,
        ): NameShowResult? {
            queried += identifier
            if (identifier != "d/testls") return null
            return NameShowResult(
                name = identifier,
                value = """{"nostr":{"names":{"m":"$alice"},"relays":{"$alice":["wss://relay.example.com"]}}}""",
            )
        }
    }

    private val noHttps =
        object : Nip05Fetcher {
            override suspend fun fetch(url: String): String = error("A Namecoin name must not go to HTTPS: $url")
        }

    @Test
    fun itHandlesNamecoinNamesOnly() {
        val resolver = NamecoinNip05Resolver { error("handles() must not build the resolver") }

        assertTrue(resolver.handles(Nip05Id("m", "testls.bit")))
        assertTrue(resolver.handles(Nip05Id("_", "TestLS.BIT")))
        assertFalse(resolver.handles(Nip05Id("m", "example.com")))
        assertFalse(resolver.handles(Nip05Id("m", "bit.example.com")))
    }

    @Test
    fun itResolvesThroughTheChain() =
        runTest {
            val electrumX = FakeElectrumX()
            val resolver = NamecoinNip05Resolver(NamecoinNameResolver(electrumX, serverListProvider = { emptyList() }))

            assertEquals(Nip05KeyInfo(alice, listOf("wss://relay.example.com")), resolver.resolve(Nip05Id("m", "testls.bit")))
            assertNull(resolver.resolve(Nip05Id("m", "nobody.bit")))
            assertEquals(listOf("d/testls", "d/nobody"), electrumX.queried)
        }

    @Test
    fun theBuilderRunsOnlyWhenANameIsLookedUp() =
        runTest {
            val electrumX = FakeElectrumX()
            var built = 0
            val client =
                Nip05Client(
                    fetcher = noHttps,
                    nameResolver =
                        NamecoinNip05Resolver {
                            built++
                            NamecoinNameResolver(electrumX, serverListProvider = { emptyList() })
                        },
                )
            val id = Nip05Id("m", "testls.bit")

            assertEquals(0, built)
            assertEquals(Nip05KeyInfo(alice, listOf("wss://relay.example.com")), client.get(id))
            assertTrue(client.verify(id, alice))
            assertFalse(client.verify(id, "b".repeat(64)))
            assertNull(client.loadRemoteSigner(id))
            assertEquals(3, built)
        }
}
