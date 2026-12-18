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
package com.vitorpamplona.quartz.buzz.membershipAuthority

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent

/**
 * Buzz's **membership authority** (NIP-MA, `docs/nips/NIP-MA.md`, buzz #10398 / #10450): a channel may
 * name one key that signs its kind:39002 member list in place of the relay. The relay still stores the
 * list and enforces access, but it can't add or remove anyone on its own, and in such a channel it
 * stores kinds 9000, 9001, 9021 and 9022 as **requests** the authority decides, answering
 * `OK true` with a message that starts with [PENDING_PREFIX].
 *
 * - kind:9007 may carry `["membership_authority", <hex key>]`; the relay repeats it on the channel's
 *   relay-signed kind:39000, beside `["community", <community UUID>]` ([authorityOf], [communityOf]).
 *   kind:39000 is discovery only: it tells a client who manages membership but grants nothing.
 * - The authority's kind:39002 is the whole member list ([parseList]); it may hand the channel on
 *   with its own `membership_authority` (another key, or [NONE] for back to the relay).
 *
 * This is the reader's side, as pure functions: well-formed check, NIP-01 ordering, the future-skew
 * rule and `valid_until`. Ground truth: `crates/buzz-core/src/membership_authority.rs`. A client that
 * trusts the relay may instead take the newest kind:39002 by `d` whoever signed it; Buzz's apps take
 * it only from the key the channel's own relay-signed kind:39000 names, on a relay that advertises
 * [NIP11_EXTENSION].
 */
object MembershipAuthority {
    const val TAG_NAME = "membership_authority"
    const val COMMUNITY_TAG = "community"
    const val VALID_UNTIL_TAG = "valid_until"

    /** A list's `membership_authority` value that hands the channel back to the relay. */
    const val NONE = "none"

    /** How far ahead of the reader's clock a list may be dated, in seconds; later lists are set aside. */
    const val MAX_FUTURE_SKEW_SECS = 10L * 60

    /** The NIP-11 `supported_extensions` entry of a relay that supports NIP-MA. */
    const val NIP11_EXTENSION = "buzz-membership-authority"

    /** How a relay starts the `OK true` message of a membership request it stored but didn't apply. */
    const val PENDING_PREFIX = "pending:"

    /** The six roles a list may give. */
    val ROLES = setOf("owner", "admin", "member", "guest", "bot", "writer")

    /** Whether an `OK` message says the relay stored a membership request without applying it. */
    fun isPendingReply(message: String?): Boolean = message?.startsWith(PENDING_PREFIX) == true

    fun isLowerHexKey(value: String): Boolean = value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }

    /** The authority a kind:9007 or kind:39000 tag names: a 64-character lowercase hex key, else null. */
    fun parseAuthority(tag: Array<String>): HexKey? {
        if (tag.size < 2 || tag[0] != TAG_NAME) return null
        return tag[1].takeIf(::isLowerHexKey)
    }

    /** The channel's membership authority, as its relay-signed kind:39000 names it. */
    fun authorityOf(tags: TagArray): HexKey? = tags.fastFirstNotNullOfOrNull(::parseAuthority)

    /** The channel's community UUID (NIP-GG's `community` tag), as kind:39000 and kind:39002 carry it. */
    fun communityOf(tags: TagArray): String? = tags.fastFirstNotNullOfOrNull { if (it.size >= 2 && it[0] == COMMUNITY_TAG && it[1].isNotEmpty()) it[1] else null }

    fun assemble(authority: HexKey): Array<String> {
        require(isLowerHexKey(authority)) { "a membership authority is a 64-character lowercase hex key" }
        return arrayOf(TAG_NAME, authority)
    }

    /** Whether a list dated [createdAt] is too far ahead of [now] to act on yet. */
    fun isFromFuture(
        createdAt: Long,
        now: Long,
    ): Boolean = createdAt > now + MAX_FUTURE_SKEW_SECS

    /**
     * Checks [event] as the channel's authority list (reader algorithm step 1): kind 39002, signed by
     * [authority], exactly one `d` = [channelId], one `community` = [community], one `t` of `stream`,
     * `forum` or `group` (= [channelType] when known), one `P` lowercase hex key (= [creator] when
     * known), at most one `valid_until` and one `membership_authority`, each exactly `[name, value]`;
     * every `p` exactly `["p", <lowercase hex key>, "", <role>]`, no key twice, and at least one owner.
     * Other tags are ignored. Doesn't verify the id or signature.
     */
    fun parseList(
        event: Event,
        authority: HexKey,
        channelId: String,
        community: String,
        channelType: String? = null,
        creator: HexKey? = null,
    ): ParsedList {
        if (event.kind != GroupMembersEvent.KIND) return ParsedList.Malformed(MalformedList.WRONG_KIND)
        if (event.pubKey != authority) return ParsedList.Malformed(MalformedList.WRONG_SIGNER)

        var d: String? = null
        var comm: String? = null
        var type: String? = null
        var p: String? = null
        var validUntil: String? = null
        var next: String? = null
        val members = LinkedHashMap<HexKey, String>()

        for (tag in event.tags) {
            val name = tag.firstOrNull() ?: continue
            val value = if (tag.size == 2) tag[1] else null
            val reason =
                when (name) {
                    "d" -> {
                        if (d != null || value == null) MalformedList.CHANNEL else null.also { d = value }
                    }

                    COMMUNITY_TAG -> {
                        if (comm != null || value == null) MalformedList.COMMUNITY else null.also { comm = value }
                    }

                    "t" -> {
                        if (type != null || value == null) MalformedList.CHANNEL_TYPE else null.also { type = value }
                    }

                    "P" -> {
                        if (p != null || value == null) MalformedList.CREATOR else null.also { p = value }
                    }

                    VALID_UNTIL_TAG -> {
                        if (validUntil != null || value == null) MalformedList.VALID_UNTIL else null.also { validUntil = value }
                    }

                    TAG_NAME -> {
                        if (next != null || value == null) MalformedList.NEXT_AUTHORITY else null.also { next = value }
                    }

                    "p" -> {
                        if (tag.size != 4 || !isLowerHexKey(tag[1]) || tag[2].isNotEmpty() || tag[3] !in ROLES) {
                            MalformedList.MEMBER_TAG
                        } else if (members.put(tag[1], tag[3]) != null) {
                            MalformedList.DUPLICATE_MEMBER
                        } else {
                            null
                        }
                    }

                    else -> {
                        null
                    }
                }
            if (reason != null) return ParsedList.Malformed(reason)
        }

        if (d != channelId) return ParsedList.Malformed(MalformedList.CHANNEL)
        if (comm != community) return ParsedList.Malformed(MalformedList.COMMUNITY)
        val listType = type
        if (listType !in LIST_CHANNEL_TYPES || (channelType != null && channelType != listType)) return ParsedList.Malformed(MalformedList.CHANNEL_TYPE)
        val listCreator = p
        if (listCreator == null || !isLowerHexKey(listCreator) || (creator != null && creator != listCreator)) return ParsedList.Malformed(MalformedList.CREATOR)
        val until =
            validUntil?.let { parseDecimal(it) ?: return ParsedList.Malformed(MalformedList.VALID_UNTIL) }
        val handoff =
            next?.let {
                when {
                    it == NONE -> NextAuthority.Relay
                    isLowerHexKey(it) -> NextAuthority.Key(it)
                    else -> return ParsedList.Malformed(MalformedList.NEXT_AUTHORITY)
                }
            }
        if ("owner" !in members.values) return ParsedList.Malformed(MalformedList.NO_OWNER)

        return ParsedList.Ok(AuthorityList(event.id, event.createdAt, listType!!, listCreator, until, handoff, members))
    }

    private val LIST_CHANNEL_TYPES = setOf("stream", "forum", "group")

    /** A decimal integer without sign or leading zeros, at most 2^63-1. */
    private fun parseDecimal(value: String): Long? {
        if (value.isEmpty() || !value.all { it in '0'..'9' }) return null
        if (value.length > 1 && value[0] == '0') return null
        return value.toLongOrNull()
    }
}

/** Why a kind:39002 is not a well-formed authority list. */
enum class MalformedList {
    WRONG_KIND,
    WRONG_SIGNER,
    CHANNEL,
    COMMUNITY,
    CHANNEL_TYPE,
    CREATOR,
    VALID_UNTIL,
    NEXT_AUTHORITY,
    MEMBER_TAG,
    DUPLICATE_MEMBER,
    NO_OWNER,
}

/** The key a list hands the channel to: its `membership_authority` tag. */
sealed interface NextAuthority {
    /** From this list on, [key] signs the channel's lists. Equal to the current authority, nothing changes. */
    data class Key(
        val key: HexKey,
    ) : NextAuthority

    /** `none`: the channel goes back to the relay; no authority list counts after this one. */
    data object Relay : NextAuthority
}

sealed interface ParsedList {
    data class Ok(
        val list: AuthorityList,
    ) : ParsedList

    data class Malformed(
        val reason: MalformedList,
    ) : ParsedList
}

/** A well-formed authority list. */
class AuthorityList(
    val id: HexKey,
    val createdAt: Long,
    val channelType: String,
    val creator: HexKey,
    val validUntil: Long?,
    val nextAuthority: NextAuthority?,
    /** Members in list order, each to its role. */
    val members: Map<HexKey, String>,
) {
    /** NIP-01 ordering: a later `created_at`, or the same `created_at` and a lower id. */
    fun isNewerThan(other: AuthorityList): Boolean = isNewer(createdAt, id, other.createdAt, other.id)

    /**
     * What the list grants at [now] to a reader outside the relay (reader algorithm steps 6 to 8):
     * nothing without a `valid_until` or past it (inclusive), else its members.
     */
    fun grants(now: Long): Map<HexKey, String>? {
        val until = validUntil ?: return null
        return if (now > until) null else members
    }

    companion object {
        fun isNewer(
            createdAt: Long,
            id: HexKey,
            otherCreatedAt: Long,
            otherId: HexKey,
        ): Boolean = createdAt > otherCreatedAt || (createdAt == otherCreatedAt && id < otherId)
    }
}
