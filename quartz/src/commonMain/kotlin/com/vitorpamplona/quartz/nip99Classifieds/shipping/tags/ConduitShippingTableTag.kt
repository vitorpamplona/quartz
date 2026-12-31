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
package com.vitorpamplona.quartz.nip99Classifieds.shipping.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Up to [maxWeightGrams], shipping costs [priceMinor]. */
@Immutable
class ShippingBand(
    val maxWeightGrams: Long,
    val priceMinor: Long,
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is ShippingBand &&
                    maxWeightGrams == other.maxWeightGrams &&
                    priceMinor == other.priceMinor
            )

    override fun hashCode(): Int {
        var result = maxWeightGrams.hashCode()
        result = 31 * result + priceMinor.hashCode()
        return result
    }
}

/** The bands for one [country] (ISO 3166-1 alpha-2, upper case), lightest first. */
@Immutable
class ShippingRule internal constructor(
    val country: String,
    val bands: List<ShippingBand>,
    /** The weights up to which there is a band whose price could not be read, lightest first. */
    private val unpriced: List<Long>,
) {
    constructor(country: String, bands: List<ShippingBand>) : this(country, bands, emptyList())

    /** The first band heavy enough. Null when there is none, or its price could not be read: the next one up would overcharge. */
    internal fun bandFor(weightGrams: Long): ShippingBand? {
        val band = bands.firstOrNull { weightGrams <= it.maxWeightGrams } ?: return null
        val unknown = unpriced.firstOrNull { weightGrams <= it }
        return if (unknown != null && unknown <= band.maxWeightGrams) null else band
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is ShippingRule &&
                    country == other.country &&
                    bands == other.bands &&
                    unpriced == other.unpriced
            )

    override fun hashCode(): Int {
        var result = country.hashCode()
        result = 31 * result + bands.hashCode()
        result = 31 * result + unpriced.hashCode()
        return result
    }
}

/** The rules of the seller's own country, or of the rest of the world. */
@Immutable
class ShippingZone(
    val rules: List<ShippingRule>,
    /** Orders from this much ship free in the zone. Null when it is not set; Conduit also writes 0 for that. */
    val freeShippingThresholdMinor: Long?,
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is ShippingZone &&
                    rules == other.rules &&
                    freeShippingThresholdMinor == other.freeShippingThresholdMinor
            )

    override fun hashCode(): Int {
        var result = rules.hashCode()
        result = 31 * result + freeShippingThresholdMinor.hashCode()
        return result
    }
}

/**
 * Conduit's own shipping rates, `["conduit_shipping_table", <version>, <json>]` on a kind 30406.
 * Its merchants publish an option with no `price` and put the rates here, by country and by the
 * weight of the package. Read only: it is Conduit's format, not the spec's.
 *
 * Prices are in the minor unit of [currency]: cents for USD, whole sats for SATS.
 */
@Immutable
class ConduitShippingTable(
    val currency: String,
    val originCountry: String?,
    val domestic: ShippingZone?,
    val international: ShippingZone?,
    val version: Long?,
) {
    /** Every country it ships to, in the seller's order. */
    fun countries(): List<String> = (domestic?.rules.orEmpty() + international?.rules.orEmpty()).map { it.country }.distinct()

    /**
     * What a package of [weightGrams] to [country] costs, in minor units: the first band heavy
     * enough. Null when it does not ship there, nothing takes that weight or the price of the band
     * that does cannot be read; never 0 for unknown.
     * [subtotalMinor] is the order's items in the same currency, for the free shipping threshold.
     */
    fun priceMinor(
        country: String,
        weightGrams: Long,
        subtotalMinor: Long? = null,
    ): Long? {
        val code = country.trim().uppercase()
        for (zone in listOfNotNull(domestic, international)) {
            val rule = zone.rules.firstOrNull { it.country == code } ?: continue
            val band = rule.bandFor(weightGrams) ?: return null
            val free = zone.freeShippingThresholdMinor
            return if (free != null && subtotalMinor != null && subtotalMinor >= free) 0 else band.priceMinor
        }
        return null
    }

    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is ConduitShippingTable &&
                    currency == other.currency &&
                    originCountry == other.originCountry &&
                    domestic == other.domestic &&
                    international == other.international &&
                    version == other.version
            )

    override fun hashCode(): Int {
        var result = currency.hashCode()
        result = 31 * result + originCountry.hashCode()
        result = 31 * result + domestic.hashCode()
        result = 31 * result + international.hashCode()
        result = 31 * result + version.hashCode()
        return result
    }
}

class ConduitShippingTableTag {
    companion object {
        const val TAG_NAME = "conduit_shipping_table"

        /** Far past the largest seen (under 10 kB); a tag bigger than this is not a rate table. */
        private const val MAX_JSON_LENGTH = 100_000

        fun isTag(tag: Array<String>) = tag.has(2) && tag[0] == TAG_NAME

        /**
         * Null for anything that is not a table with a currency and a rate. Rules and bands that do not parse are left out,
         * but a band whose price alone is unreadable leaves the weights it covers with no price.
         */
        fun parse(tag: Array<String>): ConduitShippingTable? {
            ensure(isTag(tag)) { return null }
            ensure(tag[2].length <= MAX_JSON_LENGTH) { return null }
            val json =
                try {
                    Json.parseToJsonElement(tag[2]) as? JsonObject
                } catch (_: Exception) {
                    null
                } ?: return null
            val currency = json.text("currency") ?: return null
            val domestic = zone(json["domestic"])
            val international = zone(json["international"])
            ensure(listOfNotNull(domestic, international).any { zone -> zone.rules.any { it.bands.isNotEmpty() } }) { return null }
            return ConduitShippingTable(currency, json.text("originCountry")?.uppercase(), domestic, international, json.whole("version") ?: tag[1].toLongOrNull())
        }

        private fun zone(element: Any?): ShippingZone? {
            val json = element as? JsonObject ?: return null
            val rules = (json["rules"] as? JsonArray)?.mapNotNull(::rule).orEmpty()
            if (rules.isEmpty()) return null
            return ShippingZone(rules, json.whole("freeShippingThresholdMinor")?.takeIf { it > 0 })
        }

        private fun rule(element: Any?): ShippingRule? {
            val json = element as? JsonObject ?: return null
            val country = json.text("country")?.uppercase() ?: return null
            val bands = ArrayList<ShippingBand>()
            val unpriced = ArrayList<Long>()
            for (element in json["bands"] as? JsonArray ?: return null) {
                val band = element as? JsonObject ?: continue
                val weight = band.whole("maxWeightGrams")?.takeIf { it >= 0 } ?: continue
                val price = band.whole("priceMinor")?.takeIf { it >= 0 }
                if (price == null) unpriced.add(weight) else bands.add(ShippingBand(weight, price))
            }
            if (bands.isEmpty() && unpriced.isEmpty()) return null
            return ShippingRule(country, bands.sortedBy { it.maxWeightGrams }, unpriced.sorted())
        }

        private fun JsonObject.text(name: String): String? =
            (this[name] as? JsonPrimitive)
                ?.takeIf { it.isString }
                ?.content
                ?.trim()
                ?.ifEmpty { null }

        private fun JsonObject.whole(name: String): Long? = (this[name] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
    }
}
