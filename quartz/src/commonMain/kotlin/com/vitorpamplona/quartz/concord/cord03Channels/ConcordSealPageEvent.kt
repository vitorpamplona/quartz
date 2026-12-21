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
package com.vitorpamplona.quartz.concord.cord03Channels

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.concord.cord04Roles.RankedRosterContent
import com.vitorpamplona.quartz.concord.crypto.GroupKey
import com.vitorpamplona.quartz.concord.envelope.ConcordStreamEnvelope
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * A **seal page** (CORD-03 §1, `kind:3321`): one page of a Locked Channel's sealed history, the wrap
 * ids of what stood on one read plane before the seal's `until`, newest first. It rides that plane:
 * the rumor's author, the seal's signer and the wrap's are all the plane's key, the rumor is bound to
 * the Channel and its read epoch, and it is dated one millisecond below `until`, so no read by date
 * meets it. It is fetched by event id only: the wrap's id commits to its content.
 */
@Immutable
class ConcordSealPageEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig) {
    /** The page this rumor carries, or null when its content isn't a whole page. */
    fun page(): ConcordSealPage? = ConcordSealPage.parse(content)

    companion object {
        const val KIND = 3321

        /** The unsigned page [page], bound to [channelId] at read epoch [readEpoch], dated [atMs]. */
        fun build(
            page: ConcordSealPage,
            channelId: HexKey,
            readEpoch: Long,
            atMs: Long,
            initializer: TagArrayBuilder<ConcordSealPageEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, page.toJson(), atMs.floorDiv(1000L)) {
            channelBinding(channelId, readEpoch, atMs.mod(1000L).toInt())
            initializer()
        }
    }
}

/**
 * The content of a [ConcordSealPageEvent] (CORD-03 §1): [ids], the 64-hex wrap ids of one read plane,
 * newest first, at most [MAX_IDS]; [oldestMs] and [newestMs], the dates of the oldest and newest
 * event it names; and [next], the older page after it, by its wrap's event id and the read epoch
 * that opens it, null on the oldest page of a Channel's first seal.
 */
data class ConcordSealPage(
    val ids: List<HexKey>,
    val oldestMs: Long,
    val newestMs: Long,
    val next: Link?,
) {
    /** The page after this one: its wrap's [eventId] and the [readEpoch] its plane opens under. */
    data class Link(
        val eventId: HexKey,
        val readEpoch: Long,
    )

    /** `{"ids": "<ids concatenated>", "range": [oldest, newest], "next": [id, epoch] | null}`. */
    fun toJson(): String =
        buildJsonObject {
            put("ids", ids.joinToString(""))
            put(
                "range",
                buildJsonArray {
                    add(JsonPrimitive(oldestMs))
                    add(JsonPrimitive(newestMs))
                },
            )
            put(
                "next",
                next?.let { n ->
                    buildJsonArray {
                        add(JsonPrimitive(n.eventId))
                        add(JsonPrimitive(n.readEpoch))
                    }
                } ?: JsonNull,
            )
        }.toString()

    companion object {
        /** The most ids one page names, so its wrap stays under a relay's 64 KB (CORD-03 §1). */
        const val MAX_IDS = 300

        /** A whole page, or null: ids in 64-hex runs, at most [MAX_IDS], a range whose ends are in order, `next` a link or `null`. */
        fun parse(content: String): ConcordSealPage? {
            val top =
                try {
                    Json.parseToJsonElement(content) as? JsonObject
                } catch (_: Exception) {
                    null
                } ?: return null
            val raw = (top["ids"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            if (raw.length % 64 != 0 || raw.length / 64 > MAX_IDS) return null
            val ids = ArrayList<HexKey>(raw.length / 64)
            for (i in raw.indices step 64) {
                val id = raw.substring(i, i + 64)
                if (!RankedRosterContent.isHex64(id)) return null
                ids.add(id.lowercase())
            }
            val range = top["range"] as? JsonArray ?: return null
            if (range.size != 2) return null
            val oldest = WritersLedgerDoc.u64(range[0]) ?: return null
            val newest = WritersLedgerDoc.u64(range[1]) ?: return null
            if (oldest > newest) return null
            val next =
                when (val n = top["next"]) {
                    is JsonNull -> {
                        null
                    }

                    is JsonArray -> {
                        if (n.size != 2) return null
                        val id = (n[0] as? JsonPrimitive)?.takeIf { it.isString && RankedRosterContent.isHex64(it.content) }?.content ?: return null
                        Link(id.lowercase(), WritersLedgerDoc.u64(n[1]) ?: return null)
                    }

                    else -> {
                        return null
                    }
                }
            return ConcordSealPage(ids, oldest, newest, next)
        }

        /**
         * [entries] (a wrap id, its date in ms and the read plane that carried it) as pages newest first,
         * not yet linked: a page holds one plane's ids, at most [MAX_IDS], each id once.
         */
        fun <P> paginate(entries: List<Triple<HexKey, Long, P>>): List<Pair<ConcordSealPage, P>> {
            val sorted = entries.sortedWith(compareByDescending<Triple<HexKey, Long, P>> { it.second }.thenBy { it.first.lowercase() })
            val out = ArrayList<Pair<MutableList<HexKey>, Triple<Long, Long, P>>>()
            var last: String? = null
            for ((id, at, plane) in sorted) {
                val lower = id.lowercase()
                if (lower == last) continue
                last = lower
                val tail = out.lastOrNull()
                if (tail != null && tail.second.third == plane && tail.first.size < MAX_IDS) {
                    tail.first.add(lower)
                    out[out.size - 1] = tail.first to Triple(at, tail.second.second, plane)
                } else {
                    out.add(mutableListOf(lower) to Triple(at, at, plane))
                }
            }
            return out.map { (ids, r) -> ConcordSealPage(ids, r.first, r.second, null) to r.third }
        }

        /**
         * [page] as a wrap on the read [plane] of [readEpoch], bound to [channelId], dated [atMs]: the
         * plane's key authors the rumor, signs the encrypted seal and the wrap, and the wrap's `p` is a
         * throwaway key. Its event id is what names it.
         */
        suspend fun wrap(
            page: ConcordSealPage,
            channelId: HexKey,
            readEpoch: Long,
            plane: GroupKey,
            atMs: Long,
        ): Event {
            val rumor = RumorAssembler.assembleRumor(plane.publicKeyHex, ConcordSealPageEvent.build(page, channelId, readEpoch, atMs))
            val signer = NostrSignerInternal(KeyPair(privKey = plane.secretKey))
            val seal = ConcordStreamEnvelope.seal(rumor, plane, signer, encrypted = true)
            return ConcordStreamEnvelope.wrapSeal(seal, plane, createdAt = atMs.floorDiv(1000L))
        }

        /**
         * The page [eventId] names, when [wrap] is it (CORD-03 §1): that id, its hash, at [planeAddress],
         * opened under [conversationKey] to an encrypted seal and a kind-3321 rumor the plane itself
         * wrote, bound to [channelId] at [readEpoch]. Null for anything else.
         */
        fun open(
            wrap: Event,
            eventId: HexKey,
            channelId: HexKey,
            readEpoch: Long,
            planeAddress: HexKey,
            conversationKey: ByteArray,
        ): ConcordSealPage? {
            if (!wrap.id.equals(eventId, ignoreCase = true) || !wrap.pubKey.equals(planeAddress, ignoreCase = true)) return null
            val opened = ConcordStreamEnvelope.openOrNull(wrap, planeAddress.lowercase(), conversationKey) ?: return null
            if (opened.sealKind != ConcordStreamEnvelope.KIND_SEAL_ENCRYPTED) return null
            val rumor = opened.rumor
            if (rumor.kind != ConcordSealPageEvent.KIND || !rumor.pubKey.equals(planeAddress, ignoreCase = true)) return null
            if (!ChannelChat.isBoundTo(rumor, channelId, readEpoch)) return null
            if (MsTag.orderingMs(rumor.createdAt, rumor.tags) == null) return null
            return parse(rumor.content)
        }
    }
}
