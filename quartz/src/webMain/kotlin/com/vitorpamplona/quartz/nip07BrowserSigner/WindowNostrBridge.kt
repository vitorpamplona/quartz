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

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js

/**
 * The page's own `window.nostr`. It is looked up on every request, since extensions inject it late
 * and some replace it.
 */
object WindowNostrBridge : Nip07Bridge {
    override fun supports(method: Nip07Method): Boolean = hasFunction(method.namespace.orEmpty(), method.function)

    override suspend fun getPublicKey(): String = request(Nip07Method.GET_PUBLIC_KEY)

    override suspend fun signEvent(templateJson: String): String = request(Nip07Method.SIGN_EVENT, templateJson)

    override suspend fun nip04Encrypt(
        pubKey: String,
        plaintext: String,
    ): String = request(Nip07Method.NIP04_ENCRYPT, pubKey, plaintext)

    override suspend fun nip04Decrypt(
        pubKey: String,
        ciphertext: String,
    ): String = request(Nip07Method.NIP04_DECRYPT, pubKey, ciphertext)

    override suspend fun nip44Encrypt(
        pubKey: String,
        plaintext: String,
    ): String = request(Nip07Method.NIP44_ENCRYPT, pubKey, plaintext)

    override suspend fun nip44Decrypt(
        pubKey: String,
        ciphertext: String,
    ): String = request(Nip07Method.NIP44_DECRYPT, pubKey, ciphertext)

    private suspend fun request(
        method: Nip07Method,
        first: String = "",
        second: String = "",
    ): String {
        if (!supports(method)) {
            throw if (hasNostr()) Nip07Exception.MethodNotSupported(method) else Nip07Exception.NotAvailable()
        }
        return suspendCancellableCoroutine { continuation ->
            // Resuming a cancelled continuation is ignored, but resuming one twice throws.
            callNostr(
                namespace = method.namespace.orEmpty(),
                name = method.function,
                first = first,
                second = second,
                onAnswer = { if (continuation.isActive) continuation.resume(it) },
                onFailure = { if (continuation.isActive) continuation.resumeWithException(Nip07Exception.Failed(it)) },
            )
        }
    }
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun hasNostr(): Boolean = js("(typeof globalThis.nostr === 'object' && globalThis.nostr !== null)")

@OptIn(ExperimentalWasmJsInterop::class)
private fun hasFunction(
    namespace: String,
    name: String,
): Boolean =
    js(
        """(function () {
            var target = globalThis.nostr;
            if (target && namespace) target = target[namespace];
            return !!target && typeof target[name] === 'function';
        })()""",
    )

/**
 * Calls the function as a method of the object that holds it, which extensions rely on. The event
 * crosses as JSON both ways, so the extension gets a plain object of the page's own and Kotlin a
 * string. Exactly one of the callbacks runs, whether the extension throws, rejects or answers.
 */
@OptIn(ExperimentalWasmJsInterop::class)
private fun callNostr(
    namespace: String,
    name: String,
    first: String,
    second: String,
    onAnswer: (String) -> Unit,
    onFailure: (String) -> Unit,
): Unit =
    js(
        """(function () {
            var isEvent = name === 'signEvent';
            var fail = function (error) {
                var message;
                try {
                    message = error && error.message ? String(error.message) : String(error);
                } catch (e) {
                    message = 'unknown error';
                }
                onFailure(message);
            };
            var answer = function (result) {
                var text;
                try {
                    text = isEvent && result && typeof result === 'object' ? JSON.stringify(result) : result;
                } catch (e) {
                    return fail(e);
                }
                if (typeof text === 'string') onAnswer(text);
                else onFailure('The browser extension answered with ' + (text === null ? 'null' : typeof text));
            };
            try {
                var target = namespace ? globalThis.nostr[namespace] : globalThis.nostr;
                var pending;
                if (isEvent) pending = target[name](JSON.parse(first));
                else if (namespace) pending = target[name](first, second);
                else pending = target[name]();
                Promise.resolve(pending).then(answer, fail);
            } catch (e) {
                fail(e);
            }
        })()""",
    )
