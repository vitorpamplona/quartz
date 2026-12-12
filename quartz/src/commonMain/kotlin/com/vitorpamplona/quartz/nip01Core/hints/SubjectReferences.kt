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
package com.vitorpamplona.quartz.nip01Core.hints

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.Kind
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.InternalQuartzApi

/**
 * The nostr records an event NOMINATES as what it is about: the subjects of a pointer event.
 *
 * The hint providers ([EventHintProvider], [PubKeyHintProvider], [AddressHintProvider]) list
 * every record an event links to, mentions and threading included. This is narrower: only the
 * records the event's own NIP defines as its subject, for the families whose content is *about*
 * something else (a list is found by its title, an assertion by its petname, a label by its
 * value, and the reader wants the record on the other end):
 *
 * | kind | family | subject |
 * |---|---|---|
 * | 1985 | NIP-32 label | every `e` / `p` / `a` tag (`r` and `t` name no nostr record) |
 * | 30382 / 30383 / 30384 | NIP-85 assertion | the `d` tag: a pubkey, an event id, a coordinate |
 * | 30392 / 30393 / 30394 | Trusted List | that kind's member tag, `p` / `e` / `a`, with its 0..100 score |
 * | 30000, 39089, 39092 | NIP-51 people list, follow pack, media follow pack | every public `p` tag |
 *
 * Left out on purpose: NIP-73 external ids (30385, 30395: no nostr record to name), a Trusted
 * List's `about`/observer tags (what the list was computed over, not its members), follow lists
 * (kind 3, the social graph rather than a curation) and mute lists (a nomination against).
 * Private NIP-51 entries are encrypted and never read.
 *
 * Dispatch is on [Event.kind], never on the runtime class, so a plain [Event] (one rebuilt from a
 * store row, or parsed without the module that types its kind) gives the same answer.
 * Values come back canonical so they compare as strings: ids and pubkeys as 64 lowercase hex
 * (an `e`/`p` value in another case is lowercased; an assertion's `d` must already be exact,
 * since a differently spelled `d` is a different address), coordinates re-assembled as
 * `kind:lowercase-pubkey:d` (an `naddr1…` spelling is decoded).
 *
 * What a caller DOES with the subjects (expand a search, gate on who signed the pointer, which
 * kinds a subject may convert into) is the caller's policy.
 */
class SubjectReferences(
    val eventIds: List<HexKey> = emptyList(),
    val pubKeys: List<HexKey> = emptyList(),
    /** Coordinates, `kind:pubkey:d`, canonical. */
    val addresses: List<String> = emptyList(),
    /**
     * The pointer's confidence per reference (keyed by the id, pubkey or canonical coordinate), on
     * the 0..100 scale. Only Trusted List membership carries one; a value off that scale is absent
     * rather than clamped (the Trusted List member tag's `score`). An absent entry means "as sure as the pointer
     * itself", not "unsure".
     */
    val scores: Map<String, Int> = emptyMap(),
) {
    val size: Int get() = eventIds.size + pubKeys.size + addresses.size

    fun isEmpty() = size == 0

    companion object {
        val NONE = SubjectReferences()

        /** The NIP-51 lists of people whose `p` tags are members: follow sets, follow packs, media follow packs. */
        val PEOPLE_LISTS: Set<Kind> = setOf(30000, 39089, 39092)

        /** Every kind [of] can extract a subject from; any other kind answers [NONE]. */
        val KINDS: Set<Kind> get() = KindRegistry.subjectKinds

        /**
         * The subjects [event] nominates, or [NONE] for a kind outside [KINDS]. Each family's
         * reader lives with its kinds, in its module's [KindModule.subjects].
         */
        fun of(event: Event): SubjectReferences = KindRegistry.subjects(event) ?: NONE

        /** A 64-hex `e`/`p` value, lowercased; null when it is not hex. */
        @InternalQuartzApi
        fun canonicalKey(raw: String?): HexKey? = raw?.takeIf(Hex::isHexKey)?.lowercase()

        /** A coordinate as `kind:lowercase-pubkey:d`, or null when it does not parse. */
        @InternalQuartzApi
        fun canonicalAddress(raw: String?): String? = raw?.let(Address::parse)?.let { Address.assemble(it.kind, it.pubKeyHex.lowercase(), it.dTag) }
    }
}
