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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.openagents.nipCapCapabilities.discovery.CapabilityDiscoveryEvent
import com.vitorpamplona.quartz.openagents.nipExtExtensions.listing.ExtensionListingEvent
import com.vitorpamplona.quartz.openagents.nipExtExtensions.release.ExtensionReleaseEvent

/**
 * The kinds of OpenAgents. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class OpenAgentsKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            CapabilityDiscoveryEvent.KIND,
            ExtensionListingEvent.KIND,
            ExtensionReleaseEvent.KIND,
        )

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
            CapabilityDiscoveryEvent.KIND -> {
                CapabilityDiscoveryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExtensionListingEvent.KIND -> {
                ExtensionListingEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExtensionReleaseEvent.KIND -> {
                ExtensionReleaseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // OpenAgents kinds 30184/3184/30180 -- JSON bodies, parsed. Their `t` tags are
                // protocol markers (`oa:ext:listing:v1`, `oa:cap:v1`, `oa:profile:adapter`), not
                // topics, so they skip the hashtag role the funnel would otherwise fill with them.
                // A listing is named by its title and slug and described by its description.
                is ExtensionListingEvent -> {
                    markerTaggedTiers(listOf(event.title(), event.slug()), listOf(event.description()), null)
                }

                // A release carries no prose: the package slug names it, the version qualifies it.
                is ExtensionReleaseEvent -> {
                    markerTaggedTiers(listOf(event.packageSlug()), listOf(event.version()), null)
                }

                // A capability is named by its `package/component` path and its operation ids, and
                // described by the summary its publisher wrote for selectors; the interface id is
                // machine text a searcher may still type, so it is the body tier.
                is CapabilityDiscoveryEvent -> {
                    markerTaggedTiers(listOf(event.qualifiedId()?.path()) + event.operations(), listOf(event.summary()), event.interfaceId())
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    CapabilityDiscoveryEvent.KIND to KindName("Agent Capabilities", null),
                    ExtensionListingEvent.KIND to KindName("Agent Extension Listing", null),
                    ExtensionReleaseEvent.KIND to KindName("Agent Extension Release", null),
                )
        }
    }
}
