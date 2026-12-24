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
package com.vitorpamplona.quartz.nip69P2pOrderEvents

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDevFee.MostroDevFeePaymentEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDispute.MostroDisputeEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDispute.UnrecognizedKind38386Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroInfo.MostroInfoEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroInfo.UnrecognizedKind38385Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroRating.MostroUserRatingEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroRating.UnrecognizedKind38384Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.robosatsRating.RoboSatsCoordinatorRatingEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.robosatsRating.UnrecognizedKind31986Event

/**
 * The event kinds of `com.vitorpamplona.quartz.nip69P2pOrderEvents` for `KindRegistry`:
 * `P2POrderEvent` (38383), `MostroUserRatingEvent` (38384), `MostroInfoEvent` (38385),
 * `MostroDisputeEvent` (38386), `MostroDevFeePaymentEvent` (8383),
 * `RoboSatsCoordinatorRatingEvent` (31986).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip69P2pOrderEventsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(P2POrderEvent.KIND, MostroUserRatingEvent.KIND, MostroInfoEvent.KIND, MostroDisputeEvent.KIND, MostroDevFeePaymentEvent.KIND, RoboSatsCoordinatorRatingEvent.KIND)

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
            P2POrderEvent.KIND -> {
                P2POrderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MostroUserRatingEvent.KIND -> {
                if (MostroUserRatingEvent.isMostroRating(tags)) {
                    MostroUserRatingEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38384Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroInfoEvent.KIND -> {
                if (MostroInfoEvent.isMostroInfo(tags)) {
                    MostroInfoEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38385Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroDisputeEvent.KIND -> {
                if (MostroDisputeEvent.isMostroDispute(tags)) {
                    MostroDisputeEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38386Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroDevFeePaymentEvent.KIND -> {
                MostroDevFeePaymentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RoboSatsCoordinatorRatingEvent.KIND -> {
                if (RoboSatsCoordinatorRatingEvent.isCoordinatorRating(tags)) {
                    RoboSatsCoordinatorRatingEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind31986Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            MostroUserRatingEvent.KIND -> MostroUserRatingEvent("0", "0", 0L, emptyArray(), "", "")
            MostroInfoEvent.KIND -> MostroInfoEvent("0", "0", 0L, emptyArray(), "", "")
            MostroDisputeEvent.KIND -> MostroDisputeEvent("0", "0", 0L, emptyArray(), "", "")
            RoboSatsCoordinatorRatingEvent.KIND -> RoboSatsCoordinatorRatingEvent("0", "0", 0L, emptyArray(), "", "")
            else -> null
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 38383 -- an order is looked up by who is offering it;
                // currency and payment methods are the keywords that qualify it.
                is P2POrderEvent -> {
                    tiers(event, listOf(event.makerName()), listOf(event.currency()) + event.paymentMethods().orEmpty(), null)
                }

                // kind 38385 -- a Mostro instance is looked up by its name; the currencies it
                // trades are the keywords that qualify it, as on an order.
                is MostroInfoEvent -> {
                    tiers(event, listOf(event.instanceName()), event.fiatCurrenciesAccepted().orEmpty(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                P2POrderEvent.KIND to KindName("P2P Order", "69"),
                // Kind numbers shared with other apps (Paygress, Borkstr, ...): the label names the
                // shape EventFactory reads on them.
                MostroUserRatingEvent.KIND to KindName("Mostro User Rating", null),
                MostroInfoEvent.KIND to KindName("Mostro Instance Info", null),
                MostroDisputeEvent.KIND to KindName("Mostro Dispute", null),
                MostroDevFeePaymentEvent.KIND to KindName("Mostro Dev Fee Payment", null),
                RoboSatsCoordinatorRatingEvent.KIND to KindName("RoboSats Coordinator Rating", null),
            )
}
