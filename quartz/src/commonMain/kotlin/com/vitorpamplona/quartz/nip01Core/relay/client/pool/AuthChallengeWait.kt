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
package com.vitorpamplona.quartz.nip01Core.relay.client.pool

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlinx.coroutines.CoroutineScope

/**
 * NIP-42: "When a relay advertises `auth_required` as `true` in its NIP-11 information document, it
 * MUST send an `AUTH` challenge immediately after the connection is established, [...] Clients
 * SHOULD wait for this challenge before sending `REQ` or `EVENT` messages to such relays."
 *
 * Which relays those are is the app's knowledge (it holds the NIP-11 documents), so it answers
 * [expects] when a connection opens. A relay that breaks its own promise is waited for no longer
 * than [timeoutMs].
 */
internal class AuthChallengeWait(
    val scope: CoroutineScope,
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val expects: (NormalizedRelayUrl) -> Boolean,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS = 5_000L
    }
}
