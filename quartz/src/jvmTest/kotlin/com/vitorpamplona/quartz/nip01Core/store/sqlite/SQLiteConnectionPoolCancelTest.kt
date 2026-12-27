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

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/**
 * A caller cancelled just as a reader is handed to it (a client closing its REQ while the pool is
 * busy) must give the reader back: lost ones would leave every later query, and [SQLiteConnectionPool.close],
 * waiting for good.
 */
class SQLiteConnectionPoolCancelTest {
    @Test
    fun aReaderHandedToACancelledCallerGoesBackToThePool() =
        runBlocking {
            val file = Files.createTempDirectory("pool").resolve("p.db").toString()
            val pool = SQLiteConnectionPool(BundledSQLiteDriver(), file, numReaders = 1, onConfigure = { })
            val held = CountDownLatch(1)
            val release = CountDownLatch(1)
            val holder =
                launch(Dispatchers.IO) {
                    pool.useReader {
                        held.countDown()
                        release.await(10, TimeUnit.SECONDS)
                    }
                }
            held.await(10, TimeUnit.SECONDS)
            // Waits on this thread, so once the reader is handed over it cannot resume before the cancel.
            val waiter = launch { pool.useReader { } }
            yield()
            release.countDown()
            while (!holder.isCompleted) Thread.sleep(1)
            waiter.cancel()
            waiter.join()

            assertEquals(1, assertNotNull(withTimeoutOrNull(5_000) { pool.useReader { 1 } }, "the reader was lost"))
            pool.close()
        }
}
