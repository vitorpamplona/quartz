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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.hashtag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** STORE-F11: NIP-01, "If any of these lists is empty, [...] the filter MUST NOT match any events". */
class EmptyListFilterTest : BaseDBTest() {
    val signer = NostrSignerSync()

    private val unmatchable =
        listOf(
            Filter(kinds = emptyList()),
            Filter(authors = emptyList()),
            Filter(ids = emptyList()),
            Filter(tags = mapOf("t" to emptyList())),
            Filter(tags = mapOf("d" to emptyList())),
            Filter(kinds = listOf(1), tags = mapOf("t" to emptyList())),
            Filter(tags = mapOf("t" to listOf("nostr"), "p" to emptyList())),
            Filter(search = "nostr", kinds = emptyList()),
            Filter(search = "nostr", tags = mapOf("t" to emptyList())),
        )

    @Test
    fun anEmptyListMatchesNothing() =
        forEachDB { db ->
            db.insert(signer.sign(TextNoteEvent.build("nostr one", createdAt = 1) { hashtag("nostr") }))
            db.insert(signer.sign(TextNoteEvent.build("nostr two", createdAt = 2)))

            for (filter in unmatchable) {
                val name = filter.toJson()
                assertEquals(0, db.query<Event>(filter).size, name)
                assertEquals(0, db.count(filter), name)
                assertEquals(0, db.snapshotIdsForNegentropy(listOf(filter)).size, name)

                val twice = listOf(filter, filter)
                assertEquals(0, db.query<Event>(twice).size, name)
                assertEquals(0, db.count(twice), name)
                assertEquals(0, db.snapshotIdsForNegentropy(twice).size, name)

                // In a union it adds nothing, and takes nothing from the others.
                val union = listOf(filter, Filter(tags = mapOf("t" to listOf("nostr"))))
                assertEquals(1, db.query<Event>(union).size, name)
                assertEquals(1, db.count(union), name)
                assertEquals(1, db.snapshotIdsForNegentropy(union).size, name)

                val searches = listOf(filter, Filter(search = "two"))
                assertEquals(db.query<Event>(Filter(search = "two")).size, db.query<Event>(searches).size, name)

                db.delete(filter)
                db.delete(twice)
                assertEquals(2, db.count(Filter()), name)
            }
        }

    /** With a limit and several authors or tag values, the store merges one cursor per value instead. */
    @Test
    fun anEmptyListMatchesNothingInAMergedQueryEither() =
        runBlocking {
            val db = EventStore(dbName = null, indexStrategy = DefaultIndexingStrategy(indexTagsByCreatedAtAlone = true, indexEventsByPubkeyAlone = true))
            val other = NostrSignerSync()
            db.insert(signer.sign(TextNoteEvent.build("one", createdAt = 1) { hashtag("nostr") }))
            db.insert(other.sign(TextNoteEvent.build("two", createdAt = 2) { hashtag("bitcoin") }))

            val byAuthors = Filter(authors = listOf(signer.pubKey, other.pubKey), limit = 10)
            val byTags = Filter(tags = mapOf("t" to listOf("nostr", "bitcoin")), limit = 10)
            for (filter in listOf(byAuthors, byTags)) {
                assertEquals(2, db.query<Event>(filter).size)

                val none = filter.copy(kinds = emptyList())
                assertEquals(0, db.query<Event>(none).size, none.toJson())
                var streamed = 0
                db.query<Event>(none) { streamed++ }
                db.rawQuery(listOf(none)) { streamed++ }
                assertEquals(0, streamed, none.toJson())
            }
            db.close()
        }

    @Test
    fun zeroRequiredValuesIsNoCondition() =
        forEachDB { db ->
            db.insert(signer.sign(TextNoteEvent.build("one", createdAt = 1)))
            val filter = Filter(kinds = listOf(1), tagsAll = mapOf("t" to emptyList()))
            assertEquals(1, db.query<Event>(filter).size)
            assertEquals(1, db.count(listOf(filter, filter)))
        }
}
