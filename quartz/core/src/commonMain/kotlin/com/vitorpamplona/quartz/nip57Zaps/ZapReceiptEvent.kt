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
package com.vitorpamplona.quartz.nip57Zaps

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.experimental.zapPolls.tags.PollOptionTag
import com.vitorpamplona.quartz.lightning.LnInvoiceUtil
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.aTag.aTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.events.eTag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.ZapSenderTag
import com.vitorpamplona.quartz.utils.BigDecimal
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.cache.CachedNull
import kotlin.concurrent.Volatile

@Immutable
class ZapReceiptEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    ZapReceiptEventInterface,
    EventHintProvider,
    AddressHintProvider,
    PubKeyHintProvider,
    SearchableEvent {
    // The zap comment lives in the embedded request, which [zapRequest] parses once and
    // keeps — so indexing it adds no extra parse cost.
    override fun indexableContent() = zapRequest?.content.orEmpty()

    // The read path: the same fields indexableContent() joins, without the join.
    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        // Null rather than the empty string the joined form yields: the visitor
        // drops nulls, so both sides still produce the same text.
        visitor.visit(zapRequest?.content)
    }

    override fun pubKeyHints() = tags.fastMapNotNull(PTag::parseAsHint)

    // The zapped `p` recipients, plus the sender of a public zap. The sender of an anonymous
    // or private zap (an `anon` tag in the embedded request) is a throwaway or derived key:
    // linking it would create a User, fetch metadata that never exists and record a relay hint
    // for it on every receipt. The sender is read from the embedded request, not from the
    // receipt's `P` tag, because only the request says whether the zap was anonymous; `P` is a
    // copy of that request's author anyway (NIP-57). Only `p` has a relay slot, so
    // [pubKeyHints] stays `p`-only.
    override fun linkedPubKeys(): List<HexKey> {
        val recipients = zappedAuthor()
        val request = zapRequest ?: return recipients
        if (request.hasAnonTag()) return recipients
        val sender = zappedRequestAuthor() ?: return recipients
        return recipients + sender
    }

    override fun eventHints() = tags.fastMapNotNull(ETag::parseAsHint)

    override fun linkedEventIds() = zappedPost()

    override fun addressHints() = tags.fastMapNotNull(ATag::parseAsHint)

    override fun linkedAddressIds() = zappedAddresses()

    /**
     * The embedded zap request, parsed from the `description` tag on first use and kept
     * (LocalCache stores this same object as the request's note).
     *
     * Lazy because parsing it is a second full `fromJson`, and a receipt is constructed for
     * every relay delivery: duplicates from other relays and receipts that fail verification
     * are dropped without ever needing it. `EventCache.consume` reads it right after
     * verification, on the relay thread, before the receipt goes into a Note, so readers of a
     * cached receipt (including the UI) get it already parsed.
     *
     * The one derived value here kept in a `lazy`, not a `@Volatile` field like [amount]: the
     * app keeps this object as the request's note, so every thread must get the same instance,
     * and a field written by two racing threads would hand each its own copy. `PUBLICATION` is
     * enough for that: the first value published wins and a racing thread returns it, at the
     * cost of a wasted parse, where `SYNCHRONIZED` would block it. The delegate costs ~40 B per
     * receipt at construction (`GcPressureBenchmark.derivedDataCaches`).
     */
    @delegate:kotlin.jvm.Transient
    val zapRequest: ZapRequestEvent? by lazy(LazyThreadSafetyMode.PUBLICATION) { containedPost() }

    /**
     * The invoice's amount in sats, parsed once: a heavier function used everywhere. Null when
     * there is no invoice or it doesn't parse, and that answer is kept too.
     */
    val amount: BigDecimal?
        get() {
            val cached = amountCache
            if (cached != null) return cached as? BigDecimal
            val parsed =
                try {
                    lnInvoice()?.let { LnInvoiceUtil.getAmountInSats(it) }
                } catch (e: Exception) {
                    Log.e("ZapReceiptEvent", "Failed to Parse LnInvoice ${lnInvoice()}", e)
                    null
                }
            amountCache = parsed ?: CachedNull
            return parsed
        }

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var amountCache: Any? = null // BigDecimal, or CachedNull

    override fun containedPost(): ZapRequestEvent? =
        try {
            description()?.ifBlank { null }?.let { fromJson(it) } as? ZapRequestEvent
        } catch (e: Exception) {
            Log.w("ZapReceiptEvent", "Failed to Parse Contained Post ${description()} in event $id", e)
            null
        }

    override fun zappedPost() = tags.fastMapNotNull(ETag::parseId)

    override fun zappedAuthor() = tags.fastMapNotNull(PTag::parseKey)

    override fun zappedAddresses(): List<String> = tags.fastMapNotNull(ATag::parseValidAddress)

    /** NIP-57's uppercase `P`: the zap sender, as the zap service copied it from the request. */
    fun zapSender(): HexKey? = tags.firstNotNullOfOrNull(ZapSenderTag::parseKey)

    // A malformed option is someone else's bad data, not an error worth a log line per receipt.
    override fun zappedPollOption(): Int? =
        zapRequest
            ?.tags
            ?.firstOrNull { it.size > 1 && it[0] == PollOptionTag.TAG_NAME }
            ?.get(1)
            ?.toIntOrNull()

    /** The embedded request's author: the sender, or the throwaway key of an anonymous/private zap. Null when not a valid key. */
    override fun zappedRequestAuthor(): String? = zapRequest?.pubKey?.takeIf { it.length == 64 && Hex.isHex64(it) }

    override fun amount() = amount

    fun lnInvoice() = tags.bolt11()

    /** The paid invoice's preimage, when the zap service included it. */
    fun preimage() = tags.preimage()

    private fun description() = tags.zapRequestDescription()

    companion object {
        const val KIND = 9735
        const val ALT = "Zap event"

        /**
         * The receipt a zap service publishes once [bolt11] is paid (NIP-57 Appendix E): the
         * request's recipient, zapped event and address copied over, its author as the sender,
         * and the request itself as the `description`. [createdAt] should be when the invoice
         * was paid.
         */
        fun build(
            request: ZapRequestEvent,
            bolt11: String,
            preimage: String? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<ZapReceiptEvent>.() -> Unit = {},
        ): EventTemplate<ZapReceiptEvent> {
            val recipient = requireNotNull(request.tags.fastFirstNotNullOfOrNull(PTag::parse)) { "A zap request names its recipient in a p tag" }
            return eventTemplate(KIND, "", createdAt) {
                pTag(recipient)
                zapSender(request.pubKey)
                request.tags.fastFirstNotNullOfOrNull(ETag::parse)?.let { eTag(it) }
                request.tags.fastFirstNotNullOfOrNull(ATag::parse)?.let { aTag(it) }
                bolt11(bolt11)
                zapRequest(request)
                preimage?.let { preimage(it) }
                initializer()
            }
        }
    }

    enum class ZapType {
        PUBLIC,
        PRIVATE,
        ANONYMOUS,
        NONZAP,
    }
}

@Deprecated(
    "Renamed to ZapReceiptEvent. NIP-57 names kind 9735 the zap receipt. Removed in 3.0.0.",
    ReplaceWith("ZapReceiptEvent", "com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent"),
)
typealias LnZapEvent = ZapReceiptEvent
