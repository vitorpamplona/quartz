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
package com.vitorpamplona.quartz.nip99Classifieds

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.kinds.ContentFormat
import com.vitorpamplona.quartz.kinds.FormattedContentEvent
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import kotlin.concurrent.Volatile

/**
 * A listing its seller took off sale or has not put on it (kind 30403, NIP-99's draft): the tags and
 * content of a [ClassifiedsEvent], still public. A separate class, so nothing that shows or sells
 * [ClassifiedsEvent]s takes it for one. A draft that should stay private is a NIP-37 draft instead.
 *
 * Its address is its own (`30403:…`): publishing it does not replace or retract the active
 * listing with the same `d`, which stays on sale until it is replaced or deleted.
 *
 * Not searchable: a listing that is not for sale should not come up when somebody shops.
 */
@Immutable
class InactiveClassifiedsEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: TagArray,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider,
    EventHintProvider,
    AddressHintProvider,
    FormattedContentEvent {
    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var listingCache: ClassifiedsEvent? = null

    /**
     * What the listing says, read as the active listing it would be. A view for its accessors only:
     * its kind is not this event's, so its id does not verify and it must not be stored or published.
     */
    fun listing(): ClassifiedsEvent = listingCache ?: ClassifiedsEvent(id, pubKey, createdAt, tags, content, sig).also { listingCache = it }

    fun title() = listing().title()

    override fun contentFormat() = ContentFormat.MARKDOWN

    override fun pubKeyHints() = listing().pubKeyHints()

    override fun linkedPubKeys() = listing().linkedPubKeys()

    override fun eventHints() = listing().eventHints()

    override fun linkedEventIds() = listing().linkedEventIds()

    override fun addressHints() = listing().addressHints()

    override fun linkedAddressIds() = listing().linkedAddressIds()

    /** The template that puts this listing on sale, under its `d` as a kind 30402. */
    fun activate(createdAt: Long): EventTemplate<ClassifiedsEvent> = EventTemplate(createdAt, ClassifiedsEvent.KIND, tags, content)

    companion object {
        const val KIND = 30403

        /** The inactive form of [listing], a template from [ClassifiedsEvent.build]. */
        fun build(listing: EventTemplate<ClassifiedsEvent>): EventTemplate<InactiveClassifiedsEvent> = EventTemplate(listing.createdAt, KIND, listing.tags, listing.content)
    }
}
