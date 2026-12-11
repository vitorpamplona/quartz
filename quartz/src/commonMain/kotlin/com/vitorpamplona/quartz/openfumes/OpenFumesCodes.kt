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
package com.vitorpamplona.quartz.openfumes

/** The fuels OpenFumes v1 prices. Tags keep the code as written; this names the known ones. */
enum class FuelGrade(
    val code: String,
) {
    REGULAR("regular"),
    MIDGRADE("midgrade"),
    PREMIUM("premium"),
    DIESEL("diesel"),
    E85("e85"),

    /** 88 octane with 15% ethanol, also sold as E15. */
    UNL88("unl88"),
    ;

    companion object {
        fun parse(code: String): FuelGrade? = entries.firstOrNull { it.code == code }
    }
}

/** Whether a price is the card (or posted) price or a cash-only one. */
enum class PaymentType(
    val code: String,
) {
    CREDIT("credit"),
    CASH("cash"),
    ;

    companion object {
        fun parse(code: String): PaymentType? = entries.firstOrNull { it.code == code }
    }
}

/** A station price the scorer has seen once (`reported`) or from two keys (`confirmed`). */
enum class PriceStatus(
    val code: String,
) {
    REPORTED("reported"),
    CONFIRMED("confirmed"),
    ;

    companion object {
        fun parse(code: String): PriceStatus? = entries.firstOrNull { it.code == code }
    }
}

/** Where a reported price came from. `station` is reserved by the spec for later. */
enum class PriceSource(
    val code: String,
) {
    /** Typed by the reporter. */
    NONE("none"),
    RECEIPT("receipt"),

    /** A photo of the pump. */
    PHOTO("photo"),

    /** A photo of the station's price sign. */
    SIGN("sign"),
    STATION("station"),
    ;

    companion object {
        fun parse(code: String): PriceSource? = entries.firstOrNull { it.code == code }

        /**
         * [RECEIPT], [PHOTO] or [SIGN]: the sources a v1 report's `evidence` or a station price's
         * last slot may name. Null for anything else, `none` and the reserved `station` included.
         */
        fun parseEvidence(code: String): PriceSource? =
            when (code) {
                RECEIPT.code -> RECEIPT
                PHOTO.code -> PHOTO
                SIGN.code -> SIGN
                else -> null
            }
    }
}

/** A charger's speed. A site can price its fast and slow chargers differently. */
enum class ChargerSpeed(
    val code: String,
) {
    FAST("fast"),
    SLOW("slow"),
    ;

    companion object {
        fun parse(code: String): ChargerSpeed? = entries.firstOrNull { it.code == code }
    }
}

/** Station ids are OpenStreetMap elements written as `osm:node/<id>`, `osm:way/<id>` or `osm:relation/<id>`. */
object OsmStationId {
    private const val PREFIX = "osm:"
    private val TYPES = setOf("node", "way", "relation")

    fun isValid(stationId: String): Boolean = elementPath(stationId) != null

    /** `node/123` for `osm:node/123`, or null when the id is not an OpenStreetMap element. */
    fun elementPath(stationId: String): String? {
        if (!stationId.startsWith(PREFIX)) return null
        val path = stationId.substring(PREFIX.length)
        val slash = path.indexOf('/')
        if (slash <= 0 || path.substring(0, slash) !in TYPES) return null
        val number = path.substring(slash + 1)
        // `[1-9][0-9]*`: no zero and no leading zero, so every element has one spelling.
        if (number.isEmpty() || number[0] == '0' || !number.all { it in '0'..'9' }) return null
        return path
    }

    /** The element's page on openstreetmap.org, or null when the id is not an OpenStreetMap element. */
    fun osmUrl(stationId: String): String? = elementPath(stationId)?.let { "https://www.openstreetmap.org/$it" }
}
