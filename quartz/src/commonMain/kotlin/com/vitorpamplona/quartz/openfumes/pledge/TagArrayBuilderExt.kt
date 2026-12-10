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
package com.vitorpamplona.quartz.openfumes.pledge

import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.geohash.GeoHashTag
import com.vitorpamplona.quartz.openfumes.pledge.tags.ExpiresAtTag
import com.vitorpamplona.quartz.openfumes.tags.FuelTag
import com.vitorpamplona.quartz.openfumes.tags.SatsAmountTag
import com.vitorpamplona.quartz.openfumes.tags.StationTag

fun TagArrayBuilder<FuelPledgeEvent>.station(stationId: String) = addUnique(StationTag.assemble(stationId))

fun TagArrayBuilder<FuelPledgeEvent>.stationGeohash(geohash: String) = addUnique(GeoHashTag.assembleSingle(geohash))

fun TagArrayBuilder<FuelPledgeEvent>.fuel(fuel: String) = addUnique(FuelTag.assemble(fuel))

fun TagArrayBuilder<FuelPledgeEvent>.amount(sats: Long) = addUnique(SatsAmountTag.assemble(sats))

fun TagArrayBuilder<FuelPledgeEvent>.expiresAt(time: Long) = addUnique(ExpiresAtTag.assemble(time))
