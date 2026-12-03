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
package com.vitorpamplona.quartz.nip5fSocketSigner.client

import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fJson
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fSignerHello
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The signer answering at this connector, or null when none does: nothing listens, the socket
 * is stale, or what answers doesn't greet as a NIP-5F signer able to log clients in within
 * [timeoutMs]. Reads the signer's hello and hangs up without a hello or a request of its own,
 * so it asks the user nothing and logs nothing in. Cheap enough to poll while a login screen
 * is open.
 */
suspend fun Nip5fConnector.probe(timeoutMs: Long = 1_000): Nip5fSignerHello? {
    val connection =
        try {
            withTimeoutOrNull(timeoutMs) { connect() } ?: return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
    return try {
        val line = withTimeoutOrNull(timeoutMs) { connection.readLine() } ?: return null
        (Nip5fJson.parse(line) as? Nip5fSignerHello)?.takeIf { Nip5f.METHOD_GET_PUBLIC_KEY in it.supportedMethods }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    } finally {
        connection.close()
    }
}
