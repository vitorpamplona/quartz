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

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A `window.nostr` as Kotlin sees it. The web targets have the real one, `WindowNostrBridge`; tests
 * and embedded web views can bring their own.
 *
 * It only carries requests: [NostrSignerNip07] checks the answers. Requests fail with a
 * [Nip07Exception]. They may show a prompt and stay open as long as the user leaves it, or forever
 * if the extension drops the request, so they must be cancellable, and an answer that arrives
 * after the cancellation is ignored.
 */
interface Nip07Bridge {
    /** Whether [method] can be called now. Never prompts. */
    fun supports(method: Nip07Method): Boolean

    /** The account's public key, as the extension wrote it. */
    suspend fun getPublicKey(): String

    /** Signs the JSON of a template (`created_at`, `kind`, `tags`, `content`) and returns the JSON of the event. */
    suspend fun signEvent(templateJson: String): String

    suspend fun nip04Encrypt(
        pubKey: String,
        plaintext: String,
    ): String

    suspend fun nip04Decrypt(
        pubKey: String,
        ciphertext: String,
    ): String

    suspend fun nip44Encrypt(
        pubKey: String,
        plaintext: String,
    ): String

    suspend fun nip44Decrypt(
        pubKey: String,
        ciphertext: String,
    ): String
}

/** Whether an extension is on the page, with the two functions NIP-07 requires. Never prompts. */
fun Nip07Bridge.isAvailable(): Boolean = supports(Nip07Method.GET_PUBLIC_KEY) && supports(Nip07Method.SIGN_EVENT)

/**
 * Waits up to [timeoutMs] for an extension to appear, and returns whether one did. Extensions
 * inject `window.nostr` when they get to it, which can be after the app started, and announce it
 * with no event, so this looks every [pollMs]. Never prompts.
 */
suspend fun Nip07Bridge.awaitAvailable(
    timeoutMs: Long = 3_000,
    pollMs: Long = 100,
): Boolean {
    if (isAvailable()) return true
    withTimeoutOrNull(timeoutMs) {
        while (!isAvailable()) delay(pollMs)
    }
    return isAvailable()
}
