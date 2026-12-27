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

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal

/** An extension that behaves, on [account], which a test can switch. [before] runs ahead of every request. */
class FakeNip07Bridge(
    var account: NostrSignerInternal,
) : Nip07Bridge {
    var missing: Set<Nip07Method> = emptySet()
    var before: suspend (Nip07Method) -> Unit = {}

    /** Replaces the answer of a method. */
    var answers: Map<Nip07Method, String> = emptyMap()
    val calls = mutableListOf<Nip07Method>()
    var lastTemplate: String? = null

    override fun supports(method: Nip07Method): Boolean = method !in missing

    private suspend fun answer(
        method: Nip07Method,
        real: suspend () -> String,
    ): String {
        if (!isAvailable()) throw Nip07Exception.NotAvailable()
        if (!supports(method)) throw Nip07Exception.MethodNotSupported(method)
        calls += method
        before(method)
        return answers[method] ?: real()
    }

    override suspend fun getPublicKey() = answer(Nip07Method.GET_PUBLIC_KEY) { account.pubKey }

    override suspend fun signEvent(templateJson: String) =
        answer(Nip07Method.SIGN_EVENT) {
            lastTemplate = templateJson
            account.sign<Event>(EventTemplate.fromJson(templateJson)).toJson()
        }

    override suspend fun nip04Encrypt(
        pubKey: String,
        plaintext: String,
    ) = answer(Nip07Method.NIP04_ENCRYPT) { account.nip04Encrypt(plaintext, pubKey) }

    override suspend fun nip04Decrypt(
        pubKey: String,
        ciphertext: String,
    ) = answer(Nip07Method.NIP04_DECRYPT) { account.nip04Decrypt(ciphertext, pubKey) }

    override suspend fun nip44Encrypt(
        pubKey: String,
        plaintext: String,
    ) = answer(Nip07Method.NIP44_ENCRYPT) { account.nip44Encrypt(plaintext, pubKey) }

    override suspend fun nip44Decrypt(
        pubKey: String,
        ciphertext: String,
    ) = answer(Nip07Method.NIP44_DECRYPT) { account.nip44Decrypt(ciphertext, pubKey) }
}
