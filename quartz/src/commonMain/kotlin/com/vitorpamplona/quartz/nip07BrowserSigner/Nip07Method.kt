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

/**
 * The functions NIP-07 defines on `window.nostr`. [namespace] is the object under it that holds
 * [function], null for the ones on `window.nostr` itself.
 */
enum class Nip07Method(
    val namespace: String?,
    val function: String,
) {
    GET_PUBLIC_KEY(null, "getPublicKey"),
    SIGN_EVENT(null, "signEvent"),
    NIP04_ENCRYPT("nip04", "encrypt"),
    NIP04_DECRYPT("nip04", "decrypt"),
    NIP44_ENCRYPT("nip44", "encrypt"),
    NIP44_DECRYPT("nip44", "decrypt"),
    ;

    /** As a page writes it: `getPublicKey`, `nip44.encrypt`. */
    val path: String get() = if (namespace == null) function else "$namespace.$function"
}
