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
package com.vitorpamplona.quartz.experimental.decentralizedLists

import com.vitorpamplona.quartz.experimental.decentralizedLists.header.AddressableListHeaderEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.header.ListHeaderEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.item.AddressableListItemEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.item.ListItemEvent
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.decentralizedLists` for
 * `KindRegistry`: `ListHeaderEvent` (9998), `AddressableListHeaderEvent` (39998), `ListItemEvent`
 * (9999), `AddressableListItemEvent` (39999).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalDecentralizedListsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ListHeaderEvent.KIND, AddressableListHeaderEvent.KIND, ListItemEvent.KIND, AddressableListItemEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            ListHeaderEvent.KIND -> {
                ListHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableListHeaderEvent.KIND -> {
                AddressableListHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ListItemEvent.KIND -> {
                ListItemEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableListItemEvent.KIND -> {
                AddressableListItemEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 9998/39998/9999/39999 -- a list's or item's names and titles are
                // what it is called, its description and comments what it is about. The
                // `t` values indexableContent() appends are the funnel's hashtag role
                // already, so -- as for 1111/1311/30382 -- they are not passed again, and
                // content is not part of the spec. One branch for all four: an item may
                // carry header tags (the spec's nonstandard method), and the tag helpers
                // read whichever are present. Every tag the NIP does not define is the
                // author's data: its prose values (author, subject, ...) are the text tier,
                // below both; its other values (github-username, isbn, phone, ...) the
                // keywords; its URLs the websites. Nostr's own
                // references (ids, addresses, bech32, relay URLs) stay out of every role.
                is DecentralizedListEvent -> {
                    val authored = event.tags.searchableListAuthoredFields()
                    tiers(
                        event,
                        event.tags.searchableListTitles(),
                        event.tags.searchableListDescriptions(),
                        authored.text,
                        authored.websites,
                    ).let { tiered ->
                        val keywords = cleanAll(authored.keywords).distinct()
                        if (keywords.isEmpty()) tiered else tiered.copy(keywords = keywords)
                    }
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ListHeaderEvent.KIND to KindName("Decentralized List", null),
                AddressableListHeaderEvent.KIND to KindName("Editable Decentralized List", null),
                ListItemEvent.KIND to KindName("Decentralized List Item", null),
                AddressableListItemEvent.KIND to KindName("Editable Decentralized List Item", null),
            )
}
