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
package com.vitorpamplona.quartz.nip58Badges

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip58Badges` for `KindRegistry`:
 * `AcceptedBadgeSetEvent` (30008), `BadgeAwardEvent` (8), `BadgeDefinitionEvent` (30009),
 * `ProfileBadgesEvent` (10008).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip58BadgesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(AcceptedBadgeSetEvent.KIND, BadgeAwardEvent.KIND, BadgeDefinitionEvent.KIND, ProfileBadgesEvent.KIND)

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
            AcceptedBadgeSetEvent.KIND -> {
                AcceptedBadgeSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BadgeAwardEvent.KIND -> {
                BadgeAwardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BadgeDefinitionEvent.KIND -> {
                BadgeDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProfileBadgesEvent.KIND -> {
                ProfileBadgesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is BadgeDefinitionEvent -> {
                    tiers(event, event.name(), event.description(), event.content)
                }

                // kind 30008 -- a general badge set's NIP-51 title and description.
                is AcceptedBadgeSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                AcceptedBadgeSetEvent.KIND to KindName("Accepted Badge Set", "58"),
                BadgeAwardEvent.KIND to KindName("Badge Awards", "58"),
                BadgeDefinitionEvent.KIND to KindName("Badge Definitions", "58"),
                ProfileBadgesEvent.KIND to KindName("Profile Badges", "58"),
            )
}
