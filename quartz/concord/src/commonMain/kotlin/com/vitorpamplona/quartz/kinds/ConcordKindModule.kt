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

import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListEvent
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityListFragmentEvent
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChatEditEvent
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordSealPageEvent
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordTimerNoticeEvent
import com.vitorpamplona.quartz.concord.cord04Roles.control.ControlEditionEvent
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordInviteListEvent
import com.vitorpamplona.quartz.concord.cord05Invites.bundle.ConcordInviteBundleEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The kinds of Concord. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class ConcordKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            ConcordChatEditEvent.KIND,
            ConcordTimerNoticeEvent.KIND,
            ConcordCommunityListEvent.KIND,
            ConcordCommunityListFragmentEvent.KIND,
            ControlEditionEvent.KIND,
            ConcordSealPageEvent.KIND,
            ConcordInviteListEvent.KIND,
            ConcordInviteBundleEvent.KIND,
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
            ConcordChatEditEvent.KIND -> {
                ConcordChatEditEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordTimerNoticeEvent.KIND -> {
                ConcordTimerNoticeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordCommunityListEvent.KIND -> {
                ConcordCommunityListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordCommunityListFragmentEvent.KIND -> {
                ConcordCommunityListFragmentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ControlEditionEvent.KIND -> {
                ControlEditionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordSealPageEvent.KIND -> {
                ConcordSealPageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordInviteListEvent.KIND -> {
                ConcordInviteListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ConcordInviteBundleEvent.KIND -> {
                ConcordInviteBundleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    ConcordCommunityListEvent.KIND to KindName("Concord Community List", null),
                    ConcordCommunityListFragmentEvent.KIND to KindName("Concord Community List Fragment", null),
                    ConcordInviteListEvent.KIND to KindName("Concord Invite List", null),
                    ConcordInviteBundleEvent.KIND to KindName("Concord Invite", null),
                    ConcordTimerNoticeEvent.KIND to KindName("Concord Timer Notice", null),
                    ConcordChatEditEvent.KIND to KindName("Concord Chat Edit", null),
                    ControlEditionEvent.KIND to KindName("Control Edition", null),
                    ConcordSealPageEvent.KIND to KindName("Concord Seal Page", null),
                )
        }
    }
}
