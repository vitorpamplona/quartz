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
package com.vitorpamplona.quartz.catallax.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/** Who a Catallax `p` names. */
enum class CatallaxRole(
    val code: String,
) {
    PATRON("patron"),
    ARBITER("arbiter"),
    WORKER("worker"),
    ;

    companion object {
        fun fromCode(code: String): CatallaxRole? = entries.firstOrNull { it.code == code }

        /** The draft's order when the `p` tags carry no role: patron, arbiter, worker. */
        val POSITIONAL = listOf(PATRON, ARBITER, WORKER)
    }
}

/**
 * A Catallax `p`: `["p", <pubkey>, <relay>?, <role>?]`. The draft names the role by position
 * (patron, arbiter, worker); rfp.land writes it in the fourth slot. [role] is that slot, or null.
 */
@Immutable
data class CatallaxParticipant(
    val pubKey: HexKey,
    val relayHint: NormalizedRelayUrl?,
    val role: CatallaxRole?,
) {
    fun toPTag() = PTag(pubKey, relayHint)
}

class ParticipantTag {
    companion object {
        const val TAG_NAME = "p"

        fun parse(tag: Array<String>): CatallaxParticipant? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].length == 64 && Hex.isHex64(tag[1])) { return null }
            val relay = if (tag.has(2)) RelayUrlNormalizer.normalizeHintOrNull(tag[2]) else null
            val role = if (tag.has(3)) CatallaxRole.fromCode(tag[3]) else null
            return CatallaxParticipant(tag[1], relay, role)
        }

        fun assemble(
            pubKey: HexKey,
            relay: NormalizedRelayUrl?,
            role: CatallaxRole,
        ) = arrayOf(TAG_NAME, pubKey, relay?.url ?: "", role.code)
    }
}

/**
 * The `p` tag naming [role]: the first one marked with it, or, when no `p` carries a role, the
 * one at the draft's position for it (patron first, then arbiter, then worker).
 */
fun TagArray.participant(role: CatallaxRole): CatallaxParticipant? {
    var anyMarked = false
    var positional: CatallaxParticipant? = null
    var index = 0
    val wanted = CatallaxRole.POSITIONAL.indexOf(role)
    fastForEach { tag ->
        val p = ParticipantTag.parse(tag) ?: return@fastForEach
        if (p.role == role) return p
        if (p.role != null) anyMarked = true
        if (index == wanted) positional = p
        index++
    }
    return if (anyMarked) null else positional
}
