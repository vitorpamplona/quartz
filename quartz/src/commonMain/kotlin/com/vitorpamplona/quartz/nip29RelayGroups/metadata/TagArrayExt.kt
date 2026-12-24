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
package com.vitorpamplona.quartz.nip29RelayGroups.metadata

import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_GUEST
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_MEMBER
import com.vitorpamplona.quartz.buzz.workspace.BUZZ_ROLE_WRITER
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzAdminAddsTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzChannelTypeTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzJoinRoleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzTopicTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzUnlistedTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.SupportedKindsTag

fun TagArray.buzzChannelType() = fastFirstNotNullOfOrNull(BuzzChannelTypeTag::parse)

/**
 * Buzz only: the role a person gets on joining, from the 39000's `join_role` ([BuzzJoinRoleTag]):
 * [BUZZ_ROLE_MEMBER] when absent (relays from before announce channels), and any value other than
 * `member` reads as [BUZZ_ROLE_GUEST], as the relay's own `ChannelJoinRole::parse_fail_closed` does,
 * so it never widens who may write.
 */
fun TagArray.buzzJoinRole(): String {
    val value = fastFirstNotNullOfOrNull(BuzzJoinRoleTag::parse) ?: return BUZZ_ROLE_MEMBER
    return if (value == BUZZ_ROLE_MEMBER) BUZZ_ROLE_MEMBER else BUZZ_ROLE_GUEST
}

/** Buzz only: the guests on a 39002, the `p` tags whose fourth value (the role) is [BUZZ_ROLE_GUEST]. */
fun TagArray.buzzGuests(): Set<HexKey> = buzzMembersWithRole(BUZZ_ROLE_GUEST)

/**
 * Buzz only: the write-only members on a 39002, the `p` tags whose fourth value is [BUZZ_ROLE_WRITER].
 * Only members who can read the list see them; a writer never reads it.
 */
fun TagArray.buzzWriters(): Set<HexKey> = buzzMembersWithRole(BUZZ_ROLE_WRITER)

/** Buzz only: the `p` keys of a 39002 whose fourth value (the role) is [role]. */
fun TagArray.buzzMembersWithRole(role: String): Set<HexKey> {
    var found: MutableSet<HexKey>? = null
    fastForEach { tag ->
        if (tag.size > 3 && tag[0] == PTag.TAG_NAME && tag[3] == role) {
            (found ?: HashSet<HexKey>().also { found = it }).add(tag[1])
        }
    }
    return found ?: emptySet()
}

/** Buzz only: whether a 39000 carries the bare `admin_adds` flag ([BuzzAdminAddsTag]). */
fun TagArray.buzzAdminAdds(): Boolean = fastAny(BuzzAdminAddsTag::isFlag)

/** Buzz only: a group's `handle` ([BuzzGroupHandleTag]), the name people mention it by after `@`. */
fun TagArray.buzzGroupHandle(): String? = fastFirstNotNullOfOrNull(BuzzGroupHandleTag::parse)

/** Buzz only: whether a 39000 carries the bare `mentionable` flag ([BuzzMentionableTag]). */
fun TagArray.buzzMentionableFlag(): Boolean = fastAny(BuzzMentionableTag::isFlag)

/** Buzz only: whether a 39000 carries the bare `unlisted` flag ([BuzzUnlistedTag]). */
fun TagArray.buzzUnlisted(): Boolean = fastAny(BuzzUnlistedTag::isFlag)

/** Buzz only: the channel's topic on a 39000 ([BuzzTopicTag]), or null when none is set. */
fun TagArray.buzzTopic(): String? = fastFirstNotNullOfOrNull(BuzzTopicTag::parse)

/** The first `supported_kinds` tag's kinds; null when there is none. */
fun TagArray.supportedKinds() = fastFirstNotNullOfOrNull(SupportedKindsTag::parse)
