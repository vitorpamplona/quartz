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
package com.vitorpamplona.quartz.nip5fSocketSigner.transport

/**
 * One open NIP-5F socket, as lines. Implementations must let [readLine] and [writeLine] run at
 * the same time, and let [close] unblock a pending [readLine].
 */
interface Nip5fConnection {
    /**
     * The next line without its terminator, or null at the end of the stream. Throws
     * [Nip5fLineTooLongException] for a line over [com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f.MAX_LINE_BYTES].
     *
     * Cancellable, and a cancelled call loses nothing: the client cancels the request that is
     * reading when its caller gives up, and the line it was reading may answer another request.
     * Whatever it had taken off the socket goes to the next call.
     */
    suspend fun readLine(): String?

    /**
     * True when the peer has already sent more than the lines read so far, so [readLine] can
     * return without waiting. The signer answers a request on the reading thread only when
     * nothing else is waiting; a transport that can't tell keeps the default.
     */
    fun hasBufferedInput(): Boolean = false

    /**
     * Writes [line] and a newline. Callers serialize their writes. Once any of the line is out,
     * all of it goes, even if the call is cancelled: half a line would corrupt every line after it.
     */
    suspend fun writeLine(line: String)

    /** Closes the socket, and ends a [readLine] or [writeLine] waiting on it. May be called again. */
    fun close()
}

/** Opens a connection to a signer: the client side. */
fun interface Nip5fConnector {
    /** Throws [Nip5fSignerUnavailableException] when no signer is listening. */
    suspend fun connect(): Nip5fConnection
}

/** Accepts client connections: the signer side. */
interface Nip5fListener {
    /**
     * The next client, or null once [close] was called. A client accepted as the call is
     * cancelled is closed, not dropped open.
     */
    suspend fun accept(): Nip5fConnection?

    /** Stops listening and removes the socket. */
    fun close()
}

/** A line over the 1 MiB limit. */
class Nip5fLineTooLongException : Exception("NIP-5F line over 1 MiB")

/** No signer is listening at [path]. */
class Nip5fSignerUnavailableException(
    val path: String,
    cause: Throwable? = null,
) : Exception("No NIP-5F signer is listening at $path", cause)

/**
 * Another signer already listens at [path]. Signers MUST NOT take over its socket: stop, or
 * serve at another path that clients reach through `$NOSTR_SIGNER_SOCKET`.
 */
class Nip5fSocketInUseException(
    val path: String,
) : Exception("Another NIP-5F signer is already listening at $path")
