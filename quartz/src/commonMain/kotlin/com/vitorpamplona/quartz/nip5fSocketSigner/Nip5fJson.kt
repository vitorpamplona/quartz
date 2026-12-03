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

import com.vitorpamplona.quartz.nip01Core.kite.KiteReader
import com.vitorpamplona.quartz.nip01Core.kite.KiteWriter
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.nip5fMessage
import com.vitorpamplona.quartz.nip5fSocketSigner.kite.readNip5fMessage

/**
 * The NIP-5F wire: one JSON object per line, read and written by Kite in one pass. Params and
 * results stay [Nip5fValue] slices of their line until a method decodes them.
 */
object Nip5fJson {
    /** Reads one line, never throwing: anything that isn't a NIP-5F message is a [Nip5fInvalidMessage]. */
    fun parse(line: String): Nip5fMessage =
        try {
            KiteReader.readRange(line, 0, line.length) { readNip5fMessage() }
        } catch (e: IllegalArgumentException) {
            Nip5fInvalidMessage(null, "not a JSON object")
        } catch (e: IndexOutOfBoundsException) {
            Nip5fInvalidMessage(null, "not a JSON object")
        }

    /** One line, without its newline. */
    fun write(message: Nip5fMessage): String = KiteWriter.write { nip5fMessage(message) }
}
