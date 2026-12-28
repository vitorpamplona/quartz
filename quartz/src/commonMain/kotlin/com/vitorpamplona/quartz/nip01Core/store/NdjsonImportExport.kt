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
package com.vitorpamplona.quartz.nip01Core.store

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Bulk NDJSON import/export for any [IEventStore] — one JSON event per line (the
 * on-the-wire event object, no envelope), which is the de-facto interchange format
 * across the Nostr ecosystem (`strfry import`/`export` dumps, corpus files, relay
 * backups, migrations).
 *
 * Protocol/store logic only: it operates purely on the [IEventStore] interface and
 * Quartz event types, so any Quartz consumer — a relay (geode's `import`/`export`
 * verbs), the `amy` CLI, a desktop backup/restore — can reuse it. The caller owns
 * the byte plumbing (files, stdin/stdout, compression): [import] takes a line
 * [Sequence] and [export] writes to an [Appendable].
 *
 * Both directions stream: memory is bounded to one batch ([import]) or one event
 * ([export]) regardless of corpus size, so a multi-million-event dump round-trips
 * in roughly constant memory.
 */
object NdjsonImportExport {
    /** Events per [IEventStore.batchInsert]; one store transaction per batch. */
    const val BATCH = 10_000

    /** Lines one coroutine parses and verifies: enough that handing them out costs nothing next to the work. */
    private const val PARSE_CHUNK = 256

    class ImportStats(
        /** Non-blank lines read. */
        val read: Long,
        /** Events newly stored. */
        val imported: Long,
        /** Events the store rejected — overwhelmingly duplicates (unique-id). */
        val rejected: Long,
        /** Good events the store could not write — a store-side error, not the event's. */
        val failed: Long,
        /** Events dropped for a bad signature (only when verifying). */
        val invalid: Long,
        /** Lines that didn't parse as a NIP-01 event. */
        val malformed: Long,
    ) {
        operator fun plus(o: ImportStats) = ImportStats(read + o.read, imported + o.imported, rejected + o.rejected, failed + o.failed, invalid + o.invalid, malformed + o.malformed)

        companion object {
            val ZERO = ImportStats(0, 0, 0, 0, 0, 0)
        }
    }

    /**
     * Reads one JSON event per line from [lines] and batch-inserts them into
     * [store]. When [verify], each event's Schnorr signature is checked with the
     * same `Event.verify()` a relay's `VerifyPolicy` uses, and a bad signature is
     * counted ([ImportStats.invalid]) and skipped — so an import upholds a relay's
     * verify-by-default stance rather than trusting the file. Duplicates are dropped
     * by the store's unique-id constraint and counted as [ImportStats.rejected].
     *
     * Parsing and verifying is most of the work, so each batch does it on every core. The store still
     * gets the events in the order of [lines].
     */
    suspend fun import(
        store: IEventStore,
        lines: Sequence<String>,
        verify: Boolean,
        batchSize: Int = BATCH,
    ): ImportStats {
        var read = 0L
        var imported = 0L
        var rejected = 0L
        var failed = 0L
        var invalid = 0L
        var malformed = 0L

        suspend fun insert(batch: List<Event>) {
            if (batch.isEmpty()) return
            for (outcome in store.batchInsert(batch)) {
                when (outcome) {
                    IEventStore.InsertOutcome.Accepted -> imported++
                    is IEventStore.InsertOutcome.Rejected -> rejected++
                    is IEventStore.InsertOutcome.Failed -> failed++
                }
            }
        }

        for (batch in lines.filter { it.isNotBlank() }.chunked(batchSize)) {
            read += batch.size
            val parts =
                coroutineScope {
                    batch.chunked(PARSE_CHUNK).map { part -> async(Dispatchers.Default) { parse(part, verify) } }.awaitAll()
                }
            malformed += parts.sumOf { it.malformed }
            invalid += parts.sumOf { it.invalid }
            insert(parts.flatMap { it.events })
        }
        return ImportStats(read, imported, rejected, failed, invalid, malformed)
    }

    private class Parsed(
        val events: List<Event>,
        val malformed: Int,
        val invalid: Int,
    )

    private fun parse(
        lines: List<String>,
        verify: Boolean,
    ): Parsed {
        val events = ArrayList<Event>(lines.size)
        var malformed = 0
        var invalid = 0
        for (line in lines) {
            val event = runCatching { OptimizedJsonMapper.fromJson(line) }.getOrNull()
            when {
                event == null -> malformed++
                verify && !event.verify() -> invalid++
                else -> events.add(event)
            }
        }
        return Parsed(events, malformed, invalid)
    }

    /**
     * Streams every stored event as NDJSON (one compact JSON object per line, no
     * trailing whitespace) to [out], newest-first. Returns the count written.
     */
    suspend fun export(
        store: IEventStore,
        out: Appendable,
    ): Long {
        var n = 0L
        store.query<Event>(Filter()) { event ->
            out.append(event.toJson()).append('\n')
            n++
        }
        return n
    }
}
