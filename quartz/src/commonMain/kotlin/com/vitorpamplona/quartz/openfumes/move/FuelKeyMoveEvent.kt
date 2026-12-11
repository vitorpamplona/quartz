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
package com.vitorpamplona.quartz.openfumes.move

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip31Alts.alt
import com.vitorpamplona.quartz.openfumes.move.tags.KeyMoveTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * OpenFumes key move (kind 1578): one half of moving an OpenFumes account from one key to
 * another. The old key signs one that points `to` the new key and the new key signs one that
 * points `from` the old; nothing moves until the scorer has both. It covers OpenFumes only
 * (points, claims, pledges): it does not say the old key's Nostr account has ended.
 *
 * Not searchable: a key and a direction.
 */
@Immutable
class FuelKeyMoveEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider {
    /**
     * The other key, with the direction of the move: the event's only `p`, marked `to` or `from`.
     * Null when there is not exactly one `p`, or when it names this event's own key: a key
     * cannot move to itself.
     */
    fun otherKey(): KeyMoveTag? = tags.keyMove()?.takeIf { it.pubKey != pubKey }

    /** The new key, when this is the old key's half (`to`). */
    fun newKey(): HexKey? = otherKey()?.takeIf { it.isTo() }?.pubKey

    /** The old key, when this is the new key's half (`from`). */
    fun oldKey(): HexKey? = otherKey()?.takeIf { it.isFrom() }?.pubKey

    /** Whether this half and [other] are the two halves of one move. */
    fun pairsWith(other: FuelKeyMoveEvent) =
        (newKey() == other.pubKey && other.oldKey() == pubKey) ||
            (oldKey() == other.pubKey && other.newKey() == pubKey)

    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(KeyMoveTag::parseAsHint)

    /** `MOVED_TO` / `MOVED_FROM`: the other key of the move (`p`, marked `to` or `from`). */
    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(tags.keyMoveOtherKey()?.takeIf { it != pubKey })

    companion object {
        const val KIND = 1578

        /** The old key's half: signed by the old key, pointing to [newKey]. */
        fun buildMoveTo(
            newKey: PTag,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelKeyMoveEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            movesTo(newKey)
            alt("Moving my OpenFumes account to another key")
            initializer()
        }

        /** The new key's half: signed by the new key, pointing back to [oldKey]. */
        fun buildMoveFrom(
            oldKey: PTag,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<FuelKeyMoveEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            movesFrom(oldKey)
            alt("Taking over my OpenFumes account from another key")
            initializer()
        }
    }
}
