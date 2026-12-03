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
package com.vitorpamplona.quartz.nip5fSocketSigner.server

import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A NIP-5F signer: accepts clients on [listener] and runs a [Nip5fSession] for each, answering
 * through [host]. [start] it in a scope that lives as long as the signer should; [stop] closes
 * the socket and every connection.
 */
class Nip5fSignerServer(
    private val listener: Nip5fListener,
    private val host: Nip5fSignerHost,
) {
    private val _connections = MutableStateFlow(0)

    /** How many clients are connected right now. */
    val connections: StateFlow<Int> = _connections

    private var job: Job? = null

    /**
     * Accepts clients in [scope] until [stop]. [onStopped] runs once accepting ends: with the
     * error that ended it, or null after [stop] or a cancelled scope, so the owner can tell a
     * signer that died from one that was turned off.
     */
    fun start(
        scope: CoroutineScope,
        onStopped: (Exception?) -> Unit = {},
    ): Job =
        scope
            .launch {
                var failure: Exception? = null
                try {
                    while (true) {
                        val connection = listener.accept() ?: break
                        // On IO, where the session's reads block: reading a line then needs no
                        // hop into IO and back, which costs a thread wake-up each way.
                        launch(Dispatchers.IO) {
                            _connections.update { it + 1 }
                            try {
                                Nip5fSession(connection, host).run()
                            } finally {
                                _connections.update { it - 1 }
                            }
                        }.invokeOnCompletion {
                            // The session closes it, but a session stopped before it started
                            // never runs, and its client would wait for a greeting.
                            connection.close()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "NIP-5F signer stopped accepting clients", e)
                    failure = e
                } finally {
                    listener.close()
                    onStopped(failure)
                }
            }.also { job = it }

    fun stop() {
        listener.close()
        job?.cancel()
        job = null
    }

    companion object {
        private const val TAG = "Nip5fSignerServer"
    }
}
