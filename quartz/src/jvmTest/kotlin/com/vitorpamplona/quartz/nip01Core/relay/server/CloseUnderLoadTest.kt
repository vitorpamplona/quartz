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
package com.vitorpamplona.quartz.nip01Core.relay.server

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** A relay closed while its clients publish and query leaves none of their read loops suspended. */
class CloseUnderLoadTest {
    private fun event(n: Int) = Event(n.toString(16).padStart(64, '0'), "1".padStart(64, '0'), 1_000L + n, 1, emptyArray(), "note $n", "0".repeat(128))

    @Test
    fun everyClientLoopEndsWhenTheServerCloses() {
        repeat(5) { round ->
            val store = EventStore(dbName = Files.createTempDirectory("close").resolve("e.db").toString())
            val server = NostrServer(store, { EmptyPolicy })
            val busy = CountDownLatch(500)
            // Not children of the test's coroutine, so one that hangs fails the test instead of hanging it too.
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            runBlocking {
                val clients =
                    (0 until 6).map { client ->
                        scope.async {
                            // A closed queue refuses the next publish by throwing, which ends the loop too.
                            runCatching {
                                val session = server.connect { busy.countDown() }
                                for (i in 1..3_000) {
                                    session.receive("""["EVENT",${event(client * 10_000 + i).toJson()}]""")
                                    if (i % 10 == 0) session.receive("""["REQ","r${i % 30}",{"kinds":[1],"limit":50}]""")
                                }
                            }
                        }
                    }
                assertTrue(busy.await(20, TimeUnit.SECONDS))

                val closing = scope.async { server.close() }

                assertNotNull(withTimeoutOrNull(15_000) { closing.await() }, "round $round: close() hung")
                assertNotNull(withTimeoutOrNull(15_000) { clients.awaitAll() }, "round $round: a client loop is still suspended")
            }
        }
    }
}
