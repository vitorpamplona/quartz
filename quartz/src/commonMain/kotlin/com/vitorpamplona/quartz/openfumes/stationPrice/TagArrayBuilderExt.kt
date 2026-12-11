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
package com.vitorpamplona.quartz.openfumes.stationPrice

import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.PumpWarningTag
import com.vitorpamplona.quartz.openfumes.stationPrice.tags.StationPriceTag
import com.vitorpamplona.quartz.openfumes.tags.RulesTag

fun TagArrayBuilder<FuelStationPriceEvent>.stationGeohash(geohash: String) = addUnique(GeoHashTag.assembleSingle(geohash))

fun TagArrayBuilder<FuelStationPriceEvent>.prices(prices: List<StationPriceTag>) = addAll(prices.map(StationPriceTag::assemble))

fun TagArrayBuilder<FuelStationPriceEvent>.pumpWarnings(warnings: List<PumpWarningTag>) = addAll(warnings.map(PumpWarningTag::assemble))

fun TagArrayBuilder<FuelStationPriceEvent>.rules(version: String) = addUnique(RulesTag.assemble(version))
