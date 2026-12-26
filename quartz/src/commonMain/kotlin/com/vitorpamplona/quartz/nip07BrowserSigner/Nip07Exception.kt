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
package com.vitorpamplona.quartz.nip07BrowserSigner

import com.vitorpamplona.quartz.nip01Core.core.HexKey

/**
 * What went wrong with a [Nip07Bridge] request. [NostrSignerNip07] turns these into
 * `SignerExceptions`; [AccountChanged] is the cause of the one it throws, so an app can tell a
 * switched account from other failures and offer to log in again.
 */
sealed class Nip07Exception(
    message: String,
) : Exception(message) {
    /** There is no `window.nostr` (yet). See [awaitAvailable]. */
    class NotAvailable : Nip07Exception("No NIP-07 extension on this page")

    /** The extension lacks [method]: every NIP-04 and NIP-44 one is optional. */
    class MethodNotSupported(
        val method: Nip07Method,
    ) : Nip07Exception("The browser extension does not support ${method.path}")

    /** The extension threw, rejected its promise with [message], or answered with the wrong type. */
    class Failed(
        message: String,
    ) : Nip07Exception(message)

    /** The extension is on [actual], not on the account the signer was made for. */
    class AccountChanged(
        val expected: HexKey,
        val actual: HexKey,
    ) : Nip07Exception("The browser extension is on another account: $actual instead of $expected")
}
