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
package com.vitorpamplona.quartz.concord.cord04Roles.nicknames

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.concord.cord03Channels.ms
import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitation
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Concord **Nickname** (CORD-04 §10, `kind:3315`): a Guestbook rumor (CORD-02 §5) giving the name
 * readers show for a member inside one Community, in place of their profile's. Its content is the
 * nickname, `""` clearing it, and it names its target with exactly one `["p", <target>]`. A member's
 * own takes `CHANGE_NICKNAME` and cites nothing; someone else's takes `MANAGE_NICKNAMES`, a strict
 * outrank and the signer's `vac`. Readers fold them with [ConcordNicknames].
 *
 * Not searchable: it rides only inside a community's sealed Guestbook, never as a stored event.
 */
@Immutable
class ConcordNicknameEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider {
    /** The member this Nickname names, or null when the rumor names none, several or a malformed one. */
    fun target(): HexKey? = tags.nicknameTarget()

    /** True when the signer names themselves. */
    fun isOwnNickname(): Boolean = target() == pubKey.lowercase()

    /**
     * The nickname as a reader takes it (CORD-04 §10): null when it holds a control character (the
     * rumor is dropped), else cut to its first [MAX_LENGTH] Unicode scalar values. `""` clears.
     */
    fun nickname(): String? = ConcordNicknames.readNickname(content)

    /** The Grant a moderator cites (`vac`), or null. */
    fun citation(): AuthorityCitation? = tags.nicknameCitation()

    /** The CORD-02 §4 ordering basis (`created_at * 1000 + ms`), or null when its `ms` tag is malformed or repeated. */
    fun orderingMs(): Long? = MsTag.orderingMs(createdAt, tags)

    override fun pubKeyHints(): List<PubKeyHint> = emptyList()

    /** `NAMED`: the member this Nickname is for (`p`). */
    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(target())

    companion object {
        const val KIND = 3315

        /** A Nickname's cap in Unicode scalar values (CORD-04 §10). */
        const val MAX_LENGTH = 32

        /**
         * The unsigned Nickname naming [target] [nickname] (`""` clears it). [citation] is the signer's
         * Grant when naming someone else, null for one's own. Throws when [nickname], trimmed, is past
         * [MAX_LENGTH] or holds a control character: check it with [ConcordNicknames.cleanNickname] first.
         */
        fun build(
            target: HexKey,
            nickname: String,
            citation: AuthorityCitation? = null,
            createdAt: Long = TimeUtils.now(),
            subMs: Int = MsTag.remainderFor(createdAt),
            initializer: TagArrayBuilder<ConcordNicknameEvent>.() -> Unit = {},
        ): EventTemplate<ConcordNicknameEvent> {
            val clean = requireNotNull(ConcordNicknames.cleanNickname(nickname)) { "a nickname is at most $MAX_LENGTH characters and holds no control character" }
            return eventTemplate(KIND, clean, createdAt) {
                ms(subMs)
                nicknameTarget(target)
                if (citation != null) nicknameCitation(citation)
                initializer()
            }
        }
    }
}
