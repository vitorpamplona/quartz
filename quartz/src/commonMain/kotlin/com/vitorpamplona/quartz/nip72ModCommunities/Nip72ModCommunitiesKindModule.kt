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
package com.vitorpamplona.quartz.nip72ModCommunities

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip72ModCommunities` for `KindRegistry`:
 * `CommunityDefinitionEvent` (34550), `CommunityListEvent` (10004), `CommunityPostApprovalEvent`
 * (4550), `CommunityRulesEvent` (34551).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip72ModCommunitiesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CommunityDefinitionEvent.KIND, CommunityListEvent.KIND, CommunityPostApprovalEvent.KIND, CommunityRulesEvent.KIND)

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
            CommunityDefinitionEvent.KIND -> {
                CommunityDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityListEvent.KIND -> {
                CommunityListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityPostApprovalEvent.KIND -> {
                CommunityPostApprovalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityRulesEvent.KIND -> {
                CommunityRulesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is CommunityDefinitionEvent -> {
                    tiers(event, listOf(event.name()), listOf(event.description(), event.rules()), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                CommunityDefinitionEvent.KIND to KindName("Community Def", "72"),
                CommunityListEvent.KIND to KindName("Community List", "72"),
                CommunityPostApprovalEvent.KIND to KindName("Community Post", "72"),
                CommunityRulesEvent.KIND to KindName("Community Rules", "72"),
            )
}
