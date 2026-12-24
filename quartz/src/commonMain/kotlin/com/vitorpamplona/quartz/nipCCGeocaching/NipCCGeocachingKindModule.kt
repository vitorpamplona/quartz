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
package com.vitorpamplona.quartz.nipCCGeocaching

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nipCCGeocaching` for `KindRegistry`:
 * `GeocacheListingEvent` (37516), `GeocacheFoundLogEvent` (7516), `GeocacheVerificationEvent`
 * (7517), `GeocacheCurationListEvent` (37517).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object NipCCGeocachingKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(GeocacheListingEvent.KIND, GeocacheFoundLogEvent.KIND, GeocacheVerificationEvent.KIND, GeocacheCurationListEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            GeocacheListingEvent.KIND -> {
                GeocacheListingEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheFoundLogEvent.KIND -> {
                GeocacheFoundLogEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheVerificationEvent.KIND -> {
                GeocacheVerificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheCurationListEvent.KIND -> {
                GeocacheCurationListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                GeocacheListingEvent.KIND to KindName("Geocache", "CC"),
                GeocacheFoundLogEvent.KIND to KindName("Geocache Found Log", "CC"),
                GeocacheVerificationEvent.KIND to KindName("Geocache Verification", "CC"),
                GeocacheCurationListEvent.KIND to KindName("Geocache Curation List", "CC"),
            )
}
