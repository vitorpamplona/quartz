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

import com.vitorpamplona.quartz.concord.cord04Roles.ConcordJson
import com.vitorpamplona.quartz.concord.crypto.GroupKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArrayOrNull
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip44Encryption.Nip44
import com.vitorpamplona.quartz.utils.Secp256k1Instance
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray

/**
 * One earlier Chat Plane a Public Channel's metadata publishes (CORD-03 §2 `history`): the plane
 * itself, by its own secret ([key]), and the [epoch] its messages commit. It opens and signs that one
 * plane, never another or the secret it was derived from.
 */
class ConcordHistoryPlane(
    val epoch: Long,
    val key: GroupKey,
) {
    override fun equals(other: Any?): Boolean = other is ConcordHistoryPlane && other.epoch == epoch && other.key.publicKey.contentEquals(key.publicKey)

    override fun hashCode(): Int = key.publicKeyHex.hashCode() * 31 + epoch.hashCode()
}

/**
 * A Public Channel's **published history** (CORD-03 §2): `"history": [[<epoch>, "<plane secret
 * hex>"], …]` in its plain metadata, the earlier planes its history was written on that a member may
 * not hold (a past root epoch's, or an epoch it was private at), so a member who joined after a
 * Refounding, or after a Private Channel was made public, reads what came before.
 */
object ConcordChannelHistory {
    /** The Channel metadata field (a protocol field, not a `custom` key). */
    const val FIELD = "history"

    /** At most this many planes, the oldest epochs dropped first. */
    const val MAX = 128

    private const val MAX_EPOCH = (1L shl 53) - 1

    /** The plane [secret] names: its address and self-ECDH conversation key; null for bytes that are no secret key. */
    fun planeOf(secret: ByteArray): GroupKey? {
        if (secret.size != 32 || !Secp256k1Instance.isPrivateKeyValid(secret)) return null
        val pk = KeyPair(privKey = secret).pubKey
        return GroupKey(secret.copyOf(), pk, Nip44.v2.getConversationKey(secret, pk))
    }

    /**
     * The planes a plain Channel edition's [content] publishes, in order. An entry that isn't a
     * two-element array of an integer below 2^53 and 64 hex digits naming a valid secret key names
     * nothing; past [MAX] the rest are ignored.
     */
    fun parse(content: JsonObject): List<ConcordHistoryPlane> {
        val entries = content[FIELD] as? JsonArray ?: return emptyList()
        val out = ArrayList<ConcordHistoryPlane>()
        for (entry in entries) {
            if (out.size >= MAX) break
            val arr = entry as? JsonArray ?: continue
            if (arr.size != 2) continue
            val epoch = WritersLedgerDoc.u64(arr[0])?.takeIf { it <= MAX_EPOCH } ?: continue
            val hex = (arr[1] as? JsonPrimitive)?.takeIf { it.isString && it.content.length == 64 }?.content ?: continue
            val key = hex.hexToByteArrayOrNull()?.let(::planeOf) ?: continue
            val plane = ConcordHistoryPlane(epoch, key)
            if (out.none { it.key.publicKey.contentEquals(key.publicKey) }) out.add(plane)
        }
        return out
    }

    /** [parse] of a plain edition's JSON [content]; empty when it isn't a JSON object. */
    fun parse(content: String): List<ConcordHistoryPlane> {
        val obj =
            try {
                ConcordJson.instance.parseToJsonElement(content) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return emptyList()
        return parse(obj)
    }

    /**
     * [held] with [add] merged in, each address once, oldest epochs first and dropped past [MAX];
     * null when that changes nothing (judged past the cap, so a plane older than all a full list
     * keeps is not republished).
     */
    fun merged(
        held: List<ConcordHistoryPlane>,
        add: List<ConcordHistoryPlane>,
    ): List<ConcordHistoryPlane>? {
        val all = ArrayList(held)
        for (plane in add) if (all.none { it.key.publicKey.contentEquals(plane.key.publicKey) }) all.add(plane)
        all.sortBy { it.epoch }
        val kept = all.drop(maxOf(0, all.size - MAX))
        if (kept.size == held.size && kept.all { k -> held.any { it.key.publicKey.contentEquals(k.key.publicKey) } }) return null
        return kept
    }

    /** The field's JSON value: `[[epoch, "<secret hex>"], …]`. */
    fun toJson(planes: List<ConcordHistoryPlane>): JsonArray =
        buildJsonArray {
            for (p in planes) {
                add(
                    buildJsonArray {
                        add(JsonPrimitive(p.epoch))
                        add(JsonPrimitive(p.key.secretKey.toHexKey()))
                    },
                )
            }
        }

    /** [content] publishing [add] too, every other field kept; null when it already does. */
    fun withHistory(
        content: JsonObject,
        add: List<ConcordHistoryPlane>,
    ): JsonObject? {
        val history = merged(parse(content), add) ?: return null
        return JsonObject(content + (FIELD to toJson(history)))
    }
}
