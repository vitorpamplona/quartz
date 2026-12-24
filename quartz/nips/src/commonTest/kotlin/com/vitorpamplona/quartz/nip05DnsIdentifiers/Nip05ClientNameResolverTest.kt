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
package com.vitorpamplona.quartz.nip05DnsIdentifiers

import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.ElectrumxServer
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.IElectrumXClient
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NameShowResult
import com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.NamecoinNameResolver
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class Nip05ClientNameResolverTest {
    private val alice = "a".repeat(64)
    private val bob = "b".repeat(64)

    /** Answers every address with [bob]'s key, and counts the documents it served. */
    private class CountingFetcher(
        val doc: String,
    ) : Nip05Fetcher {
        val urls = mutableListOf<String>()

        override suspend fun fetch(url: String): String {
            urls += url
            return doc
        }
    }

    /** Owns every `.bit` address and names [alice] for `m@testls.bit` only. */
    private inner class BitResolver : Nip05NameResolver {
        val asked = mutableListOf<Nip05Id>()

        override fun handles(nip05: Nip05Id) = nip05.domain.endsWith(".bit")

        override suspend fun resolve(nip05: Nip05Id): Nip05KeyInfo? {
            asked += nip05
            return if (nip05 == Nip05Id("m", "testls.bit")) Nip05KeyInfo(alice, listOf("wss://relay.example.com")) else null
        }
    }

    private fun fetcher() = CountingFetcher("""{"names":{"m":"$bob","_":"$bob"},"nip46":{"$bob":["wss://signer.example"]}}""")

    @Test
    fun theHookResolvesTheNamesItHandlesWithoutHttps() =
        runTest {
            val fetcher = fetcher()
            val resolver = BitResolver()
            val client = Nip05Client(fetcher, resolver)
            val id = Nip05Id("m", "testls.bit")

            assertEquals(Nip05KeyInfo(alice, listOf("wss://relay.example.com")), client.get(id))
            assertTrue(client.verify(id, alice))
            assertFalse(client.verify(id, bob))
            assertNull(client.get(Nip05Id("x", "testls.bit")))
            assertNull(client.loadRemoteSigner(id))
            assertEquals(emptyList<String>(), fetcher.urls)
            assertEquals(4, resolver.asked.size)
            assertSame(resolver, client.nameResolver)
        }

    @Test
    fun namesTheHookDoesNotHandleGoToTheDomain() =
        runTest {
            val fetcher = fetcher()
            val resolver = BitResolver()
            val client = Nip05Client(fetcher, resolver)
            val id = Nip05Id("m", "example.com")

            assertEquals(bob, client.get(id)?.pubkey)
            assertTrue(client.verify(id, bob))
            assertEquals(bob, client.loadRemoteSigner(id)?.signerPubKey)
            assertEquals(emptyList<Nip05Id>(), resolver.asked)
            assertTrue(fetcher.urls.isNotEmpty())
        }

    @Test
    fun withoutAHookEveryNameGoesToTheDomain() =
        runTest {
            val fetcher = fetcher()
            val client = Nip05Client(fetcher)

            assertEquals(bob, client.get(Nip05Id("m", "testls.bit"))?.pubkey)
            assertEquals(listOf(Nip05Id("m", "testls.bit").toUserUrl()), fetcher.urls)
            assertNull(client.nameResolver)
        }

    /** One `d/testls` record naming [alice] for `m`, served by a fake ElectrumX client. */
    private class OneRecordElectrumX : IElectrumXClient {
        var lookups = 0

        override suspend fun nameShowWithFallback(
            identifier: String,
            servers: List<ElectrumxServer>,
        ): NameShowResult? {
            lookups++
            if (identifier != "d/testls") return null
            return NameShowResult(
                name = identifier,
                value = """{"nostr":{"names":{"m":"${"a".repeat(64)}"},"relays":{"${"a".repeat(64)}":["wss://relay.example.com"]}}}""",
            )
        }
    }

    @Test
    fun theDeprecatedBuilderStillResolvesBitNamesOnTheChain() =
        runTest {
            val fetcher = fetcher()
            val electrumX = OneRecordElectrumX()
            val namecoin = NamecoinNameResolver(electrumX, serverListProvider = { emptyList() })
            var built = 0
            val builder = {
                built++
                namecoin
            }

            @Suppress("DEPRECATION")
            val client = Nip05Client(fetcher = fetcher, namecoinResolverBuilder = builder)
            val id = Nip05Id("m", "testls.bit")

            assertEquals(0, built)
            assertEquals(Nip05KeyInfo(alice, listOf("wss://relay.example.com")), client.get(id))
            assertTrue(client.verify(id, alice))
            assertNull(client.loadRemoteSigner(id))
            assertEquals(emptyList<String>(), fetcher.urls)
            assertEquals(2, built)
            assertEquals(2, electrumX.lookups)

            // A DNS name still goes to its domain.
            assertEquals(bob, client.get(Nip05Id("m", "example.com"))?.pubkey)

            @Suppress("DEPRECATION")
            val kept = client.namecoinResolverBuilder
            assertSame(builder, kept)
            assertTrue(client.nameResolver!!.handles(id))
        }

    @Test
    fun theDeprecatedConstructorWithoutABuilderSendsBitNamesToTheDomain() =
        runTest {
            val fetcher = fetcher()

            @Suppress("DEPRECATION")
            val client = Nip05Client(fetcher = fetcher, namecoinResolverBuilder = null)

            assertEquals(bob, client.get(Nip05Id("m", "testls.bit"))?.pubkey)
            assertEquals(1, fetcher.urls.size)
            assertNull(client.nameResolver)

            @Suppress("DEPRECATION")
            val kept = client.namecoinResolverBuilder
            assertNull(kept)
        }
}
