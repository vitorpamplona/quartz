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
class ShippingRule(
    val country: String,
    val bands: List<ShippingBand>,
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            (
                other is ShippingRule &&
                    country == other.country &&
                    bands == other.bands
            )

    override fun hashCode(): Int {
        var result = country.hashCode()
        result = 31 * result + bands.hashCode()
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
     * enough. Null when it does not ship there or nothing takes that weight; never 0 for unknown.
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
            val band = rule.bands.firstOrNull { weightGrams <= it.maxWeightGrams } ?: return null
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

        /** Null for anything that is not a table with a currency and a rate. Rules and bands that do not parse are left out. */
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
            ensure(domestic != null || international != null) { return null }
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
            val bands = (json["bands"] as? JsonArray)?.mapNotNull(::band).orEmpty().sortedBy { it.maxWeightGrams }
            return if (bands.isEmpty()) null else ShippingRule(country, bands)
        }

        private fun band(element: Any?): ShippingBand? {
            val json = element as? JsonObject ?: return null
            val weight = json.whole("maxWeightGrams") ?: return null
            val price = json.whole("priceMinor") ?: return null
            return if (weight < 0 || price < 0) null else ShippingBand(weight, price)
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
