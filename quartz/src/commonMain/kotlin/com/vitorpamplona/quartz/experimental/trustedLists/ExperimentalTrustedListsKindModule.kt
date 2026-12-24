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
package com.vitorpamplona.quartz.experimental.trustedLists

import com.vitorpamplona.quartz.experimental.trustedLists.addressables.AddressableTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.addressables.tags.AddressMemberTag
import com.vitorpamplona.quartz.experimental.trustedLists.events.EventTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.events.tags.EventMemberTag
import com.vitorpamplona.quartz.experimental.trustedLists.externalIds.ExternalIdTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.users.UserTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.users.tags.PubKeyMemberTag
import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.experimental.trustedLists` for `KindRegistry`:
 * `UserTrustedListEvent` (30392), `EventTrustedListEvent` (30393), `AddressableTrustedListEvent`
 * (30394), `ExternalIdTrustedListEvent` (30395).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object ExperimentalTrustedListsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(UserTrustedListEvent.KIND, EventTrustedListEvent.KIND, AddressableTrustedListEvent.KIND, ExternalIdTrustedListEvent.KIND)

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
            UserTrustedListEvent.KIND -> {
                UserTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EventTrustedListEvent.KIND -> {
                EventTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableTrustedListEvent.KIND -> {
                AddressableTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdTrustedListEvent.KIND -> {
                ExternalIdTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kinds 30392-30395 -- a Trusted List's title is the ONLY
                // human-authored text the family carries (`content` is a machine
                // echo of the membership, the member tags are hex ids, and
                // `metric`/`d` name the computation), so `indexableContent()` is
                // exactly `title()`. Without this branch the fallback below put
                // that title in the TERTIARY tier: a list titled "Verified Human"
                // matched the words on the same rung as a bio that happens to
                // mention them, and lost the prefix/typo columns a title gets.
                is TrustedListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                else -> {
                    null
                }
            }
        }

    override val subjectKinds: IntArray get() = intArrayOf(UserTrustedListEvent.KIND, EventTrustedListEvent.KIND, AddressableTrustedListEvent.KIND)

    override fun subjects(event: Event): SubjectReferences? =
        with(SubjectReferences) {
            when (event.kind) {
                UserTrustedListEvent.KIND -> {
                    val keyOf = { tag: Array<String> -> canonicalKey(PubKeyMemberTag.parseKey(tag)) }
                    SubjectReferences(pubKeys = event.tags.mapNotNull(keyOf), scores = event.tags.memberScores(keyOf))
                }

                EventTrustedListEvent.KIND -> {
                    val idOf = { tag: Array<String> -> canonicalKey(EventMemberTag.parseId(tag)) }
                    SubjectReferences(eventIds = event.tags.mapNotNull(idOf), scores = event.tags.memberScores(idOf))
                }

                AddressableTrustedListEvent.KIND -> {
                    val addressOf = { tag: Array<String> -> canonicalAddress(AddressMemberTag.parseAddressId(tag)) }
                    SubjectReferences(addresses = event.tags.mapNotNull(addressOf), scores = event.tags.memberScores(addressOf))
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                UserTrustedListEvent.KIND to KindName("Trusted List of Pubkeys", null),
                EventTrustedListEvent.KIND to KindName("Trusted List of Events", null),
                AddressableTrustedListEvent.KIND to KindName("Trusted List of Addressables", null),
                ExternalIdTrustedListEvent.KIND to KindName("Trusted List of External IDs", null),
            )
}
