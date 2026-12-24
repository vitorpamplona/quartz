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
package com.vitorpamplona.quartz.nip73ExternalIds

import com.vitorpamplona.quartz.nip22Comments.tags.ReplyIdentifierTag
import com.vitorpamplona.quartz.nip22Comments.tags.RootIdentifierTag
import com.vitorpamplona.quartz.nip73ExternalIds.blockchain.BlockchainId
import com.vitorpamplona.quartz.nip73ExternalIds.location.CountryId
import com.vitorpamplona.quartz.nip73ExternalIds.location.OsmId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Every row of NIP-73's table reads back from an `I`/`i` tag and writes the tags its examples show. */
class ExternalIdParseTest {
    private fun checkRow(
        scope: String,
        kind: String,
    ) {
        val root = RootIdentifierTag.parseExternalId(arrayOf("I", scope))
        val reply = ReplyIdentifierTag.parseExternalId(arrayOf("i", scope))
        assertEquals(scope, root?.toScope())
        assertEquals(kind, root?.toKind(), scope)
        assertEquals(scope, reply?.toScope())
        assertEquals(kind, reply?.toKind(), scope)
    }

    @Test
    fun everyRowOfTheTable() {
        checkRow("https://myblog.example.com/post/2012-03-27/hello-world", "web")
        checkRow("isbn:9780765382030", "isbn")
        checkRow("geo:ezs42e44yx96", "geo")
        checkRow("osm:way:5013364", "osm")
        checkRow("osm:node:240949599", "osm")
        checkRow("osm:relation:62422", "osm")
        checkRow("iso3166:VE", "iso3166")
        checkRow("iso3166:US-CA", "iso3166")
        checkRow("doi:10.1000/182", "doi")
        checkRow("#bitcoin", "#")
        checkRow("podcast:guid:c90e609a-df1e-596a-bd5e-57bcc8aad6cc", "podcast:guid")
        checkRow("podcast:item:guid:d98d189b-dc7b-45b1-8720-d4b98690f31f", "podcast:item:guid")
        checkRow("podcast:publisher:guid:18bcbf10-6701-4ffb-b255-bc057390d738", "podcast:publisher:guid")
        checkRow("bitcoin:tx:a1075db55d416d3ca199f55b6084e2115b9345e16c5cf302fc80e9d5fbf5d48d", "bitcoin:tx")
        checkRow("bitcoin:address:1HQ3Go3ggs8pFnXuHVHRytPCq5fGG8Hbhx", "bitcoin:address")
        checkRow("ethereum:1:address:0xd8da6bf26964af9d7eed9e03e53415d37aa96045", "ethereum:address")
        checkRow("ethereum:100:tx:0x98f7812be496f97f80e2e98d66358d1fc733cf34176a8356d171ea7fbbe97ccd", "ethereum:tx")
    }

    @Test
    fun osmObjects() {
        val way = OsmId.parse("osm:way:5013364")
        assertEquals("https://www.openstreetmap.org/way/5013364", way?.toUrl())
        assertEquals("osm:way:5013364", OsmId.parseUrl("https://www.openstreetmap.org/way/5013364#map=19/48.8/2.2")?.toScope())
        assertEquals("osm:node:1", OsmId.parseUrl("https://openstreetmap.org/node/1")?.toScope())
        assertNull(OsmId.parseUrl("https://www.openstreetmap.org/user/1"))
        assertNull(OsmId.parseUrl("https://openstreetmap.org.example.com/node/1"))
        assertNull(OsmId.parse("osm:way:abc"))
        assertNull(OsmId.parse("osm:changeset:1"))
        assertNull(OsmId.parse("osm:way:-1"))
        // Not NIP-73's: OpenFumes' own station codes start the same way.
        assertNull(OsmId.parse("osm:12"))
    }

    @Test
    fun idsAreWrittenInTheirCanonicalCase() {
        assertEquals("iso3166:US-CA", CountryId("us-ca").toScope())
        assertEquals("US", CountryId("us-ca").country())
        val evm = BlockchainId("Ethereum", "1", BlockchainId.Type.ADDRESS, "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045")
        assertEquals("ethereum:1:address:0xd8da6bf26964af9d7eed9e03e53415d37aa96045", evm.toScope())
        assertEquals("ethereum:address", evm.toKind())
        assertEquals("bitcoin:address:bc1qxy", BlockchainId("bitcoin", null, BlockchainId.Type.ADDRESS, "BC1QXY").toScope())
        assertEquals("bitcoin:tx:ab", BlockchainId("bitcoin", null, BlockchainId.Type.TRANSACTION, "AB").toScope())
        assertIs<BlockchainId>(BlockchainId.parse("solana:tx:5VERv8NMvzbJMEkV8xnrLkEaWRtSz9CosKDYjCJjBRnb"))
        assertNull(BlockchainId.parse("bitcoin:block:00"))
        assertNull(BlockchainId.parse("bitcoin:tx:"))
    }
}
