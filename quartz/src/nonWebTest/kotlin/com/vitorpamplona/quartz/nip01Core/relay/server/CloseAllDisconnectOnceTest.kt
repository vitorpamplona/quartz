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

import com.vitorpamplona.quartz.nip01Core.relay.server.policies.EmptyPolicy
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import kotlin.test.Test
import kotlin.test.assertEquals

/** [RelayServerListener.onDisconnect] fires once per connection, also when the server's close and the host's meet. */
class CloseAllDisconnectOnceTest {
    @Test
    fun aHostThatClosesItsSessionWhenToldOfTheDisconnectIsToldOnce() {
        val sessions = HashMap<Long, RelaySession>()
        val disconnects = ArrayList<Long>()
        val listener =
            object : RelayServerListener {
                override fun onDisconnect(connectionId: Long) {
                    disconnects.add(connectionId)
                    // The host drops the socket, and its read loop closes the session.
                    if (disconnects.size < 10) sessions.values.forEach { it.close() }
                }
            }
        val server = NostrServer(EventStore(null), { EmptyPolicy }, listener = listener)
        repeat(3) { server.connect { }.let { sessions[it.id] = it } }

        server.close()

        assertEquals(sessions.keys.sorted(), disconnects.sorted())
        assertEquals(0L, server.activeConnections)
    }
}
