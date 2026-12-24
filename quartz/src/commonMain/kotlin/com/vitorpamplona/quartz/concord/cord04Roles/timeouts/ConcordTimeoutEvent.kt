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
package com.vitorpamplona.quartz.concord.cord04Roles.timeouts

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.concord.cord03Channels.ms
import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitation
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Concord **Timeout** (CORD-04 §8, `kind:3314`): a Guestbook rumor (CORD-02 §5) by which a member
 * holding `MODERATE_MEMBERS` server-wide, who strictly outranks the target, silences them for a while.
 * Empty content, exactly one `["p", <target>]`, exactly one `["until", <unix seconds>]` (`0` lifts),
 * the `ms` ordering remainder and the signer's `vac`. Readers fold them with [ConcordTimeouts].
 *
 * Not searchable: it carries no text, only a target and a time.
 */
@Immutable
class ConcordTimeoutEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider {
    /** The silenced member, or null when the rumor names none, several or a malformed one. */
    fun target(): HexKey? = tags.timeoutTarget()

    /** When the silence ends, as written (uncapped), or null when `until` is missing, repeated or malformed. */
    fun until(): Long? = tags.timeoutUntil()

    /** [until] capped at [MAX_DURATION_SECS] past the rumor's own time, as every reader judges it. */
    fun effectiveUntil(): Long? = until()?.let { minOf(it, createdAt + MAX_DURATION_SECS) }

    /** The Grant the moderator cites (`vac`), or null. */
    fun citation(): AuthorityCitation? = tags.timeoutCitation()

    /** The CORD-02 §4 ordering basis (`created_at * 1000 + ms`), or null when its `ms` tag is malformed or repeated. */
    fun orderingMs(): Long? = MsTag.orderingMs(createdAt, tags)

    override fun pubKeyHints(): List<PubKeyHint> = emptyList()

    /** `MODERATED`: the member this Timeout silences (`p`). */
    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(target())

    companion object {
        const val KIND = 3314

        /** The longest a Timeout runs past its own time: 28 days (CORD-04 §8). */
        const val MAX_DURATION_SECS = 28L * 24 * 60 * 60

        /**
         * The unsigned Timeout silencing [target] until [untilSecs] (unix seconds, `0` lifts), citing
         * [citation] (null only for the owner). A writer keeps [untilSecs] within [MAX_DURATION_SECS] of
         * [createdAt]; readers cap it there anyway.
         */
        fun build(
            target: HexKey,
            untilSecs: Long,
            citation: AuthorityCitation?,
            createdAt: Long = TimeUtils.now(),
            subMs: Int = MsTag.remainderFor(createdAt),
            initializer: TagArrayBuilder<ConcordTimeoutEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            ms(subMs)
            timeoutTarget(target)
            until(untilSecs)
            if (citation != null) timeoutCitation(citation)
            initializer()
        }

        /** The unsigned lift of [target]'s Timeout: a Timeout with `until` `0` (CORD-04 §8). */
        fun lift(
            target: HexKey,
            citation: AuthorityCitation?,
            createdAt: Long = TimeUtils.now(),
            subMs: Int = MsTag.remainderFor(createdAt),
        ) = build(target, 0, citation, createdAt, subMs)
    }
}
