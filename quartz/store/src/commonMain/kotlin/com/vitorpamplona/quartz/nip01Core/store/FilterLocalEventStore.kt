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

/**
 * An [IEventStore] whose answers depend only on its stored events and the filter asked, the
 * way the store rules say, and on nothing else. Implementing it promises three things:
 *
 * - **Writes are filter-local.** An accepted event joins the sets of the filters it matches and
 *   removes what it supersedes (a replaceable or addressable version) or deletes (a kind 5, a
 *   kind 62), for every caller alike. No answer follows state a write feeds, such as a trust view
 *   built from follow lists or a spam score built from reports.
 * - **Search narrows.** A NIP-50 `search` only narrows the set its filter's other fields select,
 *   by facts in each event itself, with no relevance over the whole corpus cut to a `limit`.
 * - **Every caller gets the same answer.** It never reads [StoreQueryContext].
 *
 * The relay engine (`LiveEventStore`) relies on these promises: it keeps NEG-OPEN snapshots across
 * writes they can't touch, and it shares one snapshot among every caller. Quartz's SQLite
 * `EventStore` implements this interface. A store that wraps one (or gates by observer,
 * STORE-O01) does not inherit it, and implements it only if it keeps every promise.
 */
interface FilterLocalEventStore : IEventStore
