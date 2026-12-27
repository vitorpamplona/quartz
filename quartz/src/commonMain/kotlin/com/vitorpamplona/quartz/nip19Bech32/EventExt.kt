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
package com.vitorpamplona.quartz.nip19Bech32

import com.vitorpamplona.quartz.nip01Core.core.AddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.firstTagValue
import com.vitorpamplona.quartz.nip01Core.core.isAddressable
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent

/**
 * The NIP-19 reference to this event: an `naddr` for an addressable event, else an `nevent`.
 * An addressable event whose d-tag is too long for an naddr (over 255 bytes) is cited by its
 * `nevent` instead, which still resolves to this version of it.
 */
fun Event.toNIP19(relayHint: NormalizedRelayUrl? = null): String =
    (if (this is AddressableEvent) NAddress.createOrNull(kind, pubKey, dTag(), relayHint) else null)
        ?: NEvent.create(id, pubKey, kind, relayHint)

/**
 * The NIP-19 reference to this event with several [relays] as hints, chosen by its kind alone: an
 * `naddr` when the kind is in NIP-01's addressable range (30000-39999), else an `nevent`. Unlike the
 * single-hint overload it does not depend on Quartz knowing the kind, so an event of any app gets
 * the right one. An addressable event whose `d` tag is missing, empty or too long for an naddr (over
 * 255 bytes) is cited by its `nevent`.
 */
fun Event.toNIP19(relays: List<NormalizedRelayUrl>): String {
    val dTag = if (kind.isAddressable()) tags.firstTagValue("d") else null
    return dTag?.ifEmpty { null }?.let { NAddress.createOrNull(kind, pubKey, it, relays) }
        ?: NEvent.create(id, pubKey, kind, relays)
}
