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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive

/**
 * [delegate] for the length of one read by [job]: its statements throw [CancellationException] once
 * the job is cancelled. A read doesn't suspend, so nothing else stopped it: a relay client that sent
 * a REQ for everything and left held one of the few readers until the last row, and four of those
 * held the relay.
 *
 * Between rows only: SQLite sorts and counts within one `step()`, and the driver can't interrupt that.
 */
internal class CancellableConnection(
    private val delegate: SQLiteConnection,
    private val job: Job,
) : SQLiteConnection by delegate {
    override fun prepare(sql: String): SQLiteStatement = CancellableStatement(delegate.prepare(sql), job)

    private class CancellableStatement(
        private val delegate: SQLiteStatement,
        private val job: Job,
    ) : SQLiteStatement by delegate {
        private var steps = 0

        override fun step(): Boolean {
            if (steps++ % STEPS_PER_CHECK == 0) job.ensureActive()
            return delegate.step()
        }
    }

    private companion object {
        const val STEPS_PER_CHECK = 64
    }
}
