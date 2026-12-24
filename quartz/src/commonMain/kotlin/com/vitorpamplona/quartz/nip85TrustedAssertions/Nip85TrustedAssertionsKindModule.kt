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
package com.vitorpamplona.quartz.nip85TrustedAssertions

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip85TrustedAssertions.addressables.AddressableAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.events.EventAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.externalIds.ExternalIdAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip85TrustedAssertions` for `KindRegistry`:
 * `UserAssertionEvent` (30382), `EventAssertionEvent` (30383), `AddressableAssertionEvent`
 * (30384), `ExternalIdAssertionEvent` (30385), `TrustProviderListEvent` (10040).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip85TrustedAssertionsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(UserAssertionEvent.KIND, EventAssertionEvent.KIND, AddressableAssertionEvent.KIND, ExternalIdAssertionEvent.KIND, TrustProviderListEvent.KIND)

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
            UserAssertionEvent.KIND -> {
                UserAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EventAssertionEvent.KIND -> {
                EventAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableAssertionEvent.KIND -> {
                AddressableAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdAssertionEvent.KIND -> {
                ExternalIdAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TrustProviderListEvent.KIND -> {
                TrustProviderListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 30382 -- a contact card's petname is a trust provider's
                // NAME for a person, the direct analogue of kind 0's `name`, and
                // its summary is the description beside it. The encrypted half of
                // the card stays out, as it always has: petName()/summary() read
                // the public tag array only, and build() puts both in the NIP-44
                // content, so a card authored by this library has NO public text
                // beyond its topics.
                //
                // topics() is deliberately absent: it is `TopicTag`, which is the
                // `t` tag under another name (same predicate, same array), so the
                // tiers() funnel already carries every topic in the hashtag role.
                // Passing them again would index the same words twice -- which is
                // what the fallback below was doing, since indexableContent()
                // concatenates the topics INTO the body while the funnel added
                // them as hashtags. Whether that role is tokenized or kept as
                // keywords is the backend's call, per IndexableFields.
                is UserAssertionEvent -> {
                    tiers(event, event.petName(), event.summary(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val subjectKinds: IntArray get() = intArrayOf(UserAssertionEvent.KIND, EventAssertionEvent.KIND, AddressableAssertionEvent.KIND)

    override fun subjects(event: Event): SubjectReferences? =
        with(SubjectReferences) {
            when (event.kind) {
                UserAssertionEvent.KIND -> {
                    SubjectReferences(pubKeys = listOfNotNull(exactKey(event.tags.dTag())))
                }

                EventAssertionEvent.KIND -> {
                    SubjectReferences(eventIds = listOfNotNull(exactKey(event.tags.dTag())))
                }

                AddressableAssertionEvent.KIND -> {
                    SubjectReferences(addresses = listOfNotNull(canonicalAddress(event.tags.dTag())))
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                UserAssertionEvent.KIND to KindName("Contact Card", "85"),
                TrustProviderListEvent.KIND to KindName("Trusted Providers", "85"),
                EventAssertionEvent.KIND to KindName("Event Assertion", "85"),
                AddressableAssertionEvent.KIND to KindName("Addressable Assertion", "85"),
                ExternalIdAssertionEvent.KIND to KindName("External ID Assertion", "85"),
            )
}
