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

import com.vitorpamplona.quartz.concord.cord02Community.ConcordChannel
import com.vitorpamplona.quartz.concord.cord04Roles.ChannelEntity
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordJson
import com.vitorpamplona.quartz.concord.cord04Roles.RankKey
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * A Category (CORD-03 §4, vsk 15 at its random 32-byte `category_id`): a sidebar group a Channel
 * files under with its own `category` field. [name] is cut to 64 UTF-8 bytes as a Channel's is;
 * [position] is a rank key ordering Categories among themselves, null when absent or malformed.
 */
data class ConcordCategory(
    val categoryIdHex: HexKey,
    val name: String,
    val position: String?,
)

/** One rendered sidebar group: a Category (null: the uncategorized run, always first) and its Channels in order. */
data class ConcordChannelGroup(
    val category: ConcordCategory?,
    val channels: List<ConcordChannel>,
)

object ConcordCategories {
    /** A reader folds at most this many Categories, the lowest ids not deleted (CORD-03 §4). */
    const val MAX_CATEGORIES = 100

    /** A Category edition's fields: its name and position, or null when its content is no JSON object. */
    data class Read(
        val name: String,
        val position: String?,
        val deleted: Boolean,
    )

    private fun objectOf(content: String): JsonObject? =
        try {
            ConcordJson.instance.parseToJsonElement(content) as? JsonObject
        } catch (_: Exception) {
            null
        }

    /** Reads a Category edition's [content]; a `name` or `position` of another type reads as absent. */
    fun read(content: String): Read? {
        val obj = objectOf(content) ?: return null
        val deleted = (obj["deleted"] as? JsonPrimitive)?.booleanOrNull == true
        val name = (obj["name"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        return Read(cut(name), ConcordChannelOrder.positionOf(obj), deleted)
    }

    /** [name] cut at a code point boundary to [ChannelEntity.NAME_MAX_BYTES] UTF-8 bytes. */
    fun cut(name: String): String {
        if (name.encodeToByteArray().size <= ChannelEntity.NAME_MAX_BYTES) return name
        val sb = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < name.length) {
            val cp = name.codePointAtCompat(i)
            val chars = if (cp > 0xFFFF) 2 else 1
            val piece = name.substring(i, i + chars)
            val size = piece.encodeToByteArray().size
            if (bytes + size > ChannelEntity.NAME_MAX_BYTES) break
            sb.append(piece)
            bytes += size
            i += chars
        }
        return sb.toString()
    }

    private fun String.codePointAtCompat(i: Int): Int {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            return 0x10000 + ((c.code - 0xD800) shl 10) + (this[i + 1].code - 0xDC00)
        }
        return c.code
    }

    /**
     * A Category edition's content: [name] (refused empty or past 64 bytes) and [position], laid
     * over the [prior] head's content so every field this client doesn't model survives (CORD-03 §4).
     */
    fun encode(
        name: String,
        position: String?,
        prior: String? = null,
    ): String {
        require(ChannelEntity.isValidName(name)) { "Category name must be 1..${ChannelEntity.NAME_MAX_BYTES} UTF-8 bytes" }
        require(position == null || RankKey.isRankKey(position)) { "position must be a rank key" }
        val base = prior?.let(::objectOf)?.toMutableMap() ?: LinkedHashMap()
        base.remove("deleted")
        base["name"] = JsonPrimitive(name)
        if (position != null) base["position"] = JsonPrimitive(position) else base.remove("position")
        return JsonObject(base).toString()
    }

    /** A Category's deletion: `deleted` alone (CORD-03 §4). */
    fun deletion(): String = "{\"deleted\":true}"

    /** The `category` a Channel's [content] (its edition, or its opened seal) files under, or null when absent or not 32 bytes of hex. */
    fun categoryOf(content: JsonObject): HexKey? {
        val p = content["category"] as? JsonPrimitive ?: return null
        if (!p.isString) return null
        val v = p.content
        return v.lowercase().takeIf { v.length == 64 && v.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }
    }

    /** [categoryOf] of a plain Channel edition's JSON [content]. */
    fun categoryOf(content: String): HexKey? = objectOf(content)?.let(::categoryOf)

    /**
     * Lays `category` onto a Channel edition's [content]: [categoryIdHex], or removed when null
     * (moving a Channel is one edition, on the Channel, CORD-03 §4).
     */
    fun withCategory(
        content: String,
        categoryIdHex: HexKey?,
    ): String {
        val base = objectOf(content)?.toMutableMap() ?: return content
        if (categoryIdHex != null) base["category"] = JsonPrimitive(categoryIdHex.lowercase()) else base.remove("category")
        return JsonObject(base).toString()
    }

    /** Categories among themselves: by rank key (absent after present), then name as UTF-8 bytes, then id. */
    val comparator: Comparator<ConcordCategory> =
        Comparator { a, b ->
            ConcordChannelOrder.compare(a.position, null, a.name, a.categoryIdHex, b.position, null, b.name, b.categoryIdHex)
        }

    /**
     * The sidebar (CORD-03 §4): uncategorized Channels first (a Channel whose `category` names no
     * folded Category among them), then each Category in its order with its Channels in theirs.
     * A Category shows only while it holds at least one of [channels] (the ones the viewer sees).
     */
    fun group(
        channels: Collection<ConcordChannel>,
        categories: Map<HexKey, ConcordCategory>,
    ): List<ConcordChannelGroup> {
        val byCategory = channels.groupBy { c -> c.category?.takeIf { it in categories } }
        val out = ArrayList<ConcordChannelGroup>()
        byCategory[null]?.let { out.add(ConcordChannelGroup(null, ConcordChannelOrder.sorted(it))) }
        for (cat in categories.values.sortedWith(comparator)) {
            val inIt = byCategory[cat.categoryIdHex] ?: continue
            out.add(ConcordChannelGroup(cat, ConcordChannelOrder.sorted(inIt)))
        }
        return out
    }
}
