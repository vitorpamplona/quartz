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
package com.vitorpamplona.quartz.nip59Giftwrap.rumors

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.utils.EventFactory

class RumorAssembler {
    companion object {
        /**
         * The rumor [signer] would sign [ev] into, without signing it: its id is final, because
         * the tags [signer] stamps at signing ([NostrSigner.finalTags]) are in it. NIP-17 wraps
         * rumors unsigned, so a client can show its own message under this id before the seals
         * are built, and hand this same rumor to `NIP17Factory.wrapMessageNIP17`.
         */
        fun <T : Event> assembleRumor(
            signer: NostrSigner,
            ev: EventTemplate<T>,
        ) = assembleRumor<T>(
            signer.pubKey,
            ev.createdAt,
            ev.kind,
            signer.finalTags(ev.tags),
            ev.content,
        )

        fun <T : Event> assembleRumor(
            pubKey: HexKey,
            ev: EventTemplate<T>,
        ) = assembleRumor<T>(
            pubKey,
            ev.createdAt,
            ev.kind,
            ev.tags,
            ev.content,
        )

        fun <T : Event> assembleRumor(
            pubKey: HexKey,
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ) = EventFactory.create(
            id = EventHasher.hashId(pubKey, createdAt, kind, tags, content),
            pubKey = pubKey,
            createdAt = createdAt,
            kind = kind,
            tags = tags,
            content = content,
            sig = "",
        ) as T
    }
}
