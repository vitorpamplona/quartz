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
package com.vitorpamplona.quartz.nip5fSocketSigner

import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnection
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fLineTooLongException
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSignerUnavailableException
import com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fSocketInUseException
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.ClosedChannelException
import java.nio.channels.ClosedSelectorException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.channels.SelectionKey
import java.nio.channels.Selector
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.PosixFilePermissions

/** The NIP-5F socket path for this process: `$NOSTR_SIGNER_SOCKET`, else `~/.local/share/nostr/signer.sock`. */
fun Nip5f.defaultSocketPath(): Path = Path.of(socketPath(System.getProperty("user.home"), System::getenv))

/**
 * A [Nip5fConnection] over a connected Unix domain [SocketChannel], in non-blocking mode.
 *
 * A write goes out on the caller's thread whenever the socket has room, which is nearly always:
 * hopping to [Dispatchers.IO] and back for it costs a thread wake-up each way, about a third of
 * a request's round trip. Only a write the peer is too slow to take waits, on IO, for room.
 * Reads wait in a [Selector] on the reader's thread. Non-blocking, a channel is also not closed
 * when the thread using it is interrupted, so cancelling a read or a write leaves it open.
 */
class UnixSocketConnection(
    private val channel: SocketChannel,
) : Nip5fConnection {
    private val readSelector: Selector
    private val writeSelector: Selector

    init {
        channel.configureBlocking(false)
        readSelector = Selector.open()
        writeSelector = Selector.open()
        channel.register(readSelector, SelectionKey.OP_READ)
        channel.register(writeSelector, SelectionKey.OP_WRITE)
    }

    private val buffer = ByteArray(READ_BUFFER_BYTES)
    private val readBuffer = ByteBuffer.wrap(buffer)
    private var start = 0
    private var end = 0

    /** A line that spans reads, gathered here; kept between lines only while small. */
    private var pending = ByteArray(0)

    // How much of a line that spans reads is gathered so far, and whether it is already too long.
    // Fields, not locals: a read cancelled halfway through a line picks it up again next time.
    private var length = 0
    private var tooLong = false

    /**
     * A line taken out of the buffer by a read that was then cancelled: `runInterruptible` drops
     * the result of a block that finished as it was cancelled, so the line waits here for the next
     * read instead of being lost with it.
     */
    private var ready: String? = null

    override suspend fun readLine(): String? {
        ready?.let {
            ready = null
            return it
        }
        val line = runInterruptible(Dispatchers.IO) { readLineBlocking()?.also { ready = it } }
        ready = null
        return line
    }

    private fun readLineBlocking(): String? {
        while (true) {
            if (start == end) {
                val read =
                    try {
                        readBuffer.clear()
                        readSome()
                    } catch (e: ClosedChannelException) {
                        -1
                    } catch (e: ClosedSelectorException) {
                        -1
                    } catch (e: IOException) {
                        -1
                    }
                if (read < 0) {
                    val last = if (length > 0 && !tooLong) takePending() else null
                    length = 0
                    tooLong = false
                    return last
                }
                start = 0
                end = read
            }
            var k = start
            while (k < end && buffer[k] != NEWLINE) k++
            if (k < end && length == 0) {
                // The whole line is in the read buffer: decoded from there, copied nowhere.
                val from = start
                start = k + 1
                return decode(buffer, from, k)
            }
            val chunk = k - start
            if (!tooLong) {
                if (length + chunk > Nip5f.MAX_LINE_BYTES) {
                    tooLong = true
                } else {
                    if (length + chunk > pending.size) pending = pending.copyOf(maxOf(length + chunk, pending.size * 2, READ_BUFFER_BYTES))
                    buffer.copyInto(pending, length, start, k)
                    length += chunk
                }
            }
            if (k < end) {
                start = k + 1
                if (tooLong) {
                    length = 0
                    tooLong = false
                    throw Nip5fLineTooLongException()
                }
                return takePending()
            }
            start = end
        }
    }

    /** Reads what has arrived, waiting for something when nothing has; -1 at the end of the stream. */
    private fun readSome(): Int {
        while (true) {
            val read = channel.read(readBuffer)
            if (read != 0) return read
            // runInterruptible interrupts this thread to cancel: the selector wakes, and this ends it.
            if (Thread.interrupted()) throw InterruptedException()
            readSelector.select()
            readSelector.selectedKeys().clear()
        }
    }

    private fun takePending(): String {
        val line = decode(pending, 0, length)
        length = 0
        if (pending.size > READ_BUFFER_BYTES) pending = ByteArray(0)
        return line
    }

    /** `bytes[from until to]` as UTF-8, without a trailing CR (CRLF is tolerated). */
    private fun decode(
        bytes: ByteArray,
        from: Int,
        to: Int,
    ): String {
        val last = if (to > from && bytes[to - 1] == CR) to - 1 else to
        return String(bytes, from, last - from, Charsets.UTF_8)
    }

    // The line and its newline go out in one gathering write, without copying the line to append
    // one. What the socket takes right away goes from this thread; the rest waits on IO for room,
    // and is not cancellable there, not even before it starts: half a line would corrupt every
    // message after it. close() ends the wait.
    override suspend fun writeLine(line: String) {
        val buffers = arrayOf(ByteBuffer.wrap(line.encodeToByteArray()), ByteBuffer.wrap(NEWLINE_BYTES))
        channel.write(buffers)
        if (!buffers[1].hasRemaining()) return
        withContext(Dispatchers.IO + NonCancellable) {
            while (buffers[1].hasRemaining()) {
                if (channel.write(buffers) == 0L) {
                    writeSelector.select()
                    writeSelector.selectedKeys().clear()
                }
            }
        }
    }

    override fun hasBufferedInput(): Boolean = ready != null || start < end

    override fun close() {
        try {
            channel.close()
        } catch (e: IOException) {
            Log.d(TAG, "close", e)
        }
        // Wakes a reader or a writer waiting on them, which then finds the channel closed.
        try {
            readSelector.close()
            writeSelector.close()
        } catch (e: IOException) {
            Log.d(TAG, "close selectors", e)
        }
    }

    companion object {
        private const val TAG = "UnixSocketConnection"
        private const val NEWLINE = '\n'.code.toByte()
        private const val CR = '\r'.code.toByte()
        private val NEWLINE_BYTES = byteArrayOf(NEWLINE)

        /** Most lines fit in one read; a 1 MiB one takes 16. */
        private const val READ_BUFFER_BYTES = 64 * 1024

        /** Opens [path], or throws [Nip5fSignerUnavailableException] when nobody listens there. */
        fun open(path: Path): UnixSocketConnection {
            val channel = SocketChannel.open(StandardProtocolFamily.UNIX)
            try {
                channel.connect(UnixDomainSocketAddress.of(path))
            } catch (e: IOException) {
                channel.close()
                throw Nip5fSignerUnavailableException(path.toString(), e)
            }
            return UnixSocketConnection(channel)
        }

        /** True when a signer answers at [path]. */
        fun isListening(path: Path): Boolean {
            if (!Files.exists(path)) return false
            return try {
                SocketChannel.open(StandardProtocolFamily.UNIX).use { it.connect(UnixDomainSocketAddress.of(path)) }
                true
            } catch (e: IOException) {
                false
            }
        }
    }
}

/** Connects to the signer at [path], by default [Nip5f.defaultSocketPath]. */
class UnixSocketConnector(
    val path: Path = Nip5f.defaultSocketPath(),
) : Nip5fConnector {
    override suspend fun connect(): Nip5fConnection = runInterruptible(Dispatchers.IO) { UnixSocketConnection.open(path) }
}

/**
 * Listens at [path] as a NIP-5F signer. Use [bind]: it makes the folder `0700` and the socket
 * `0600` where the file system has POSIX permissions, and refuses to take over a socket another
 * signer listens on.
 */
class UnixSocketListener private constructor(
    val path: Path,
    private val server: ServerSocketChannel,
    private val lockChannel: FileChannel?,
    private val lock: FileLock?,
) : Nip5fListener {
    @Volatile private var closed = false

    // Non-blocking, waiting in a selector: runInterruptible cancels by interrupting the thread, and
    // an interrupted blocking accept() throws even when it has just accepted a client, whose socket
    // is then lost, open, with that client waiting for a greeting. Here an interrupt only wakes the
    // selector.
    private val acceptSelector: Selector =
        Selector.open().also {
            server.configureBlocking(false)
            server.register(it, SelectionKey.OP_ACCEPT)
        }

    override suspend fun accept(): Nip5fConnection? {
        var accepted: SocketChannel? = null
        val channel =
            try {
                runInterruptible(Dispatchers.IO) {
                    try {
                        while (!closed) {
                            server.accept()?.let {
                                accepted = it
                                return@runInterruptible it
                            }
                            if (Thread.interrupted()) throw InterruptedException()
                            acceptSelector.select()
                            acceptSelector.selectedKeys().clear()
                        }
                        null
                    } catch (e: ClosedChannelException) {
                        null
                    } catch (e: ClosedSelectorException) {
                        null
                    } catch (e: IOException) {
                        if (closed) null else throw e
                    }
                }
            } catch (e: CancellationException) {
                // Accepted as this was cancelled: runInterruptible drops the result, and the
                // client would wait for a greeting on a socket nobody holds.
                accepted?.close()
                throw e
            } ?: return null
        return UnixSocketConnection(channel)
    }

    override fun close() {
        if (closed) return
        closed = true
        try {
            server.close()
        } catch (e: IOException) {
            Log.d(TAG, "close", e)
        }
        // Wakes an accept() waiting on it, which then finds the listener closed.
        try {
            acceptSelector.close()
        } catch (e: IOException) {
            Log.d(TAG, "close selector", e)
        }
        try {
            Files.deleteIfExists(path)
        } catch (e: IOException) {
            Log.w(TAG, "Could not remove the NIP-5F socket $path", e)
        }
        try {
            lock?.release()
            lockChannel?.close()
        } catch (e: IOException) {
            Log.d(TAG, "unlock", e)
        }
    }

    companion object {
        private const val TAG = "UnixSocketListener"

        private val posix = FileSystems.getDefault().supportedFileAttributeViews().contains("posix")

        /**
         * Binds a signer socket at [path].
         *
         * Signers MUST NOT take over a socket another signer listens on, so this throws
         * [Nip5fSocketInUseException] when:
         * - another process holds `<path>.lock` (a signer that binds through this class), or
         * - something answers at [path] (any other NIP-5F signer).
         *
         * A socket file nobody answers on is left over from a signer that died: it is removed. The
         * lock file serializes that check between two signers starting at once, which would
         * otherwise each see a stale socket and the second would delete the first's.
         */
        fun bind(path: Path = Nip5f.defaultSocketPath()): UnixSocketListener {
            val parent = path.toAbsolutePath().parent
            createPrivateDirectory(parent)

            val lockPath = path.resolveSibling(path.fileName.toString() + ".lock")
            val lockChannel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            val lock =
                try {
                    lockChannel.tryLock()
                } catch (e: OverlappingFileLockException) {
                    // This process already serves there.
                    null
                } catch (e: IOException) {
                    lockChannel.close()
                    throw e
                }
            if (lock == null) {
                lockChannel.close()
                throw Nip5fSocketInUseException(path.toString())
            }

            try {
                if (Files.exists(path)) {
                    if (UnixSocketConnection.isListening(path)) throw Nip5fSocketInUseException(path.toString())
                    Files.delete(path)
                }

                val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
                try {
                    server.bind(UnixDomainSocketAddress.of(path))
                    if (posix) Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
                    return UnixSocketListener(path, server, lockChannel, lock)
                } catch (e: Exception) {
                    server.close()
                    Files.deleteIfExists(path)
                    throw e
                }
            } catch (e: Exception) {
                lock.release()
                lockChannel.close()
                throw e
            }
        }

        /** The spec's own folder, `~/.local/share/nostr`: one only signers use. */
        private val SPEC_FOLDER: Path = Path.of(".local", "share", "nostr")

        /**
         * Makes the socket's folder, `0700`, when it is missing. An existing folder keeps its
         * permissions (the socket itself is `0600`), unless it is the spec's own folder and the
         * user's: another tool may have made that one open. A folder like `/tmp` or `$HOME`,
         * named through `$NOSTR_SIGNER_SOCKET`, is never changed.
         */
        private fun createPrivateDirectory(dir: Path) {
            if (!Files.exists(dir)) {
                if (posix) {
                    Files.createDirectories(dir, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")))
                } else {
                    Files.createDirectories(dir)
                }
            } else if (posix && dir.endsWith(SPEC_FOLDER) && Files.getOwner(dir).name == System.getProperty("user.name")) {
                Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
            }
        }
    }
}
