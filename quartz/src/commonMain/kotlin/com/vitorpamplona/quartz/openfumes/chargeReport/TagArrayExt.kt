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
package com.vitorpamplona.quartz.openfumes.chargeReport

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.openfumes.chargeReport.tags.ChargeCostTag

fun TagArray.chargeCosts() = fastMapNotNull(ChargeCostTag::parse)

/**
 * The price (free, or per kWh, minute or hour) when the `cost` tags read as OpenFumes reads them:
 * every one parses, exactly one is the price, at most one is a session fee, and a free price has
 * none. Null otherwise.
 */
fun TagArray.chargePrice() = wellFormedCost(fee = false)

/** The session fee of costs that read as in [chargePrice], or null when there is none or they don't. */
fun TagArray.chargeSessionFee() = wellFormedCost(fee = true)

private fun TagArray.wellFormedCost(fee: Boolean): ChargeCostTag? {
    var price: ChargeCostTag? = null
    var sessionFee: ChargeCostTag? = null
    for (tag in this) {
        if (tag.isEmpty() || tag[0] != ChargeCostTag.TAG_NAME) continue
        val cost = ChargeCostTag.parse(tag) ?: return null
        if (cost.isSessionFee()) {
            if (sessionFee != null) return null
            sessionFee = cost
        } else {
            if (price != null) return null
            price = cost
        }
    }
    if (price == null || (price.isFree() && sessionFee != null)) return null
    return if (fee) sessionFee else price
}
