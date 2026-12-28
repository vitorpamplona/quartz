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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class UserHexResolverTest {
    private val bob = "a".repeat(64)

    private val client =
        Nip05Client(
            object : Nip05Fetcher {
                override suspend fun fetch(url: String) = if (url.endsWith("?name=bob")) """{"names":{"bob":"$bob"}}""" else """{"names":{}}"""
            },
        )

    /**
     * A NIP-05 address resolves through its domain, whatever its length. The bech32/hex path ran
     * first, and its lenient hex fallback decoded an even-length address (`bob@signer.example`)
     * into a few bogus bytes, so the lookup never happened; odd-length ones only got through
     * because the decode threw.
     */
    @Test
    fun aNip05AddressResolvesThroughItsDomain() =
        runTest {
            assertEquals(bob, resolveUserHexOrNull("bob@example.com", client))
            assertEquals(bob, resolveUserHexOrNull("bob@signer.example", client))
            assertNull(resolveUserHexOrNull("alice@example.com", client))
        }

    @Test
    fun keysStillResolveWithoutTheNetwork() =
        runTest {
            assertEquals(bob, resolveUserHexOrNull(bob, null))
        }

    private val npub = bob.hexToByteArray().toNpub()
    private val relay = RelayUrlNormalizer.normalize("wss://relay.example.com/")

    private val lookups = mutableListOf<String>()

    private val rootClient =
        Nip05Client(
            object : Nip05Fetcher {
                override suspend fun fetch(url: String): String {
                    lookups.add(url)
                    return """{"names":{"_":"$bob"},"relays":{"$bob":["wss://relay.example.com","not a relay"]}}"""
                }
            },
        )

    @Test
    fun aBech32CodeMayCarryAUriSchemeOrAnAt() =
        runTest {
            listOf(npub, " $npub ", "nostr:$npub", "NOSTR:$npub", "@$npub", "nostr:@$npub", npub.uppercase()).forEach {
                assertEquals(bob, resolveUserHexOrNull(it, null), it)
            }
        }

    /** The code was looked for anywhere in the input, so a petname path of ROOT's friend was ROOT. */
    @Test
    fun textThatOnlyContainsACodeIsNobody() =
        runTest {
            listOf("~$npub/friend", "$npub/friend", "$npub,", "see $npub", "$npub friend", "x$npub", "${npub}q").forEach {
                assertNull(resolveUserHexOrNull(it, client), it)
            }
        }

    @Test
    fun aBareDomainIsItsRootAccountWithTheRelaysTheDocumentLists() =
        runTest {
            listOf("example.com", "@example.com", "_@example.com", "Example.com").forEach {
                val user = resolveUserOrNull(it, rootClient)
                assertEquals(bob, user?.pubkey, it)
                assertEquals(listOf(relay), user?.relays, it)
            }
            assertEquals(setOf("https://example.com/.well-known/nostr.json?name=_"), lookups.toSet())
        }

    @Test
    fun anNprofileKeepsItsHintsAndCostsNoLookup() =
        runTest {
            val user = resolveUserOrNull(NProfile.create(bob, listOf(relay)), rootClient)
            assertEquals(bob, user?.pubkey)
            assertEquals(listOf(relay), user?.relays)
            assertEquals(bob, resolveUserOrNull(bob, rootClient)?.pubkey)
            assertEquals(emptyList(), lookups)
        }
}
