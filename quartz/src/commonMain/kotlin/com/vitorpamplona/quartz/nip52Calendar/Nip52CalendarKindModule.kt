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
package com.vitorpamplona.quartz.nip52Calendar

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip52Calendar` for `KindRegistry`:
 * `CalendarDateSlotEvent` (31922), `CalendarCollectionEvent` (31924), `CalendarTimeSlotEvent`
 * (31923), `CalendarRSVPEvent` (31925).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip52CalendarKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CalendarDateSlotEvent.KIND, CalendarCollectionEvent.KIND, CalendarTimeSlotEvent.KIND, CalendarRSVPEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            CalendarDateSlotEvent.KIND -> {
                CalendarDateSlotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarCollectionEvent.KIND -> {
                CalendarCollectionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarTimeSlotEvent.KIND -> {
                CalendarTimeSlotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarRSVPEvent.KIND -> {
                CalendarRSVPEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is CalendarCollectionEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is CalendarDateSlotEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                is CalendarTimeSlotEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                CalendarDateSlotEvent.KIND to KindName("Day Appointment", "52"),
                CalendarCollectionEvent.KIND to KindName("Calendar", "52"),
                CalendarTimeSlotEvent.KIND to KindName("Appointment", "52"),
                CalendarRSVPEvent.KIND to KindName("Appt RSVP", "52"),
            )
}
