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
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.js
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** [WindowNostrBridge] against a `window.nostr` written in JavaScript, as an extension's is. */
class WindowNostrBridgeTest {
    private val me = NostrSignerInternal(KeyPair("9d0f4a3b1c2e5d6f7a8b9c0d1e2f3a4b5c6d7e8f9a0b1c2d3e4f5a6b7c8d9e0f".hexToByteArray()))

    @AfterTest
    fun removeExtension() = uninstall()

    @Test
    fun noExtension() =
        runTest {
            assertFalse(WindowNostrBridge.isAvailable())
            assertFalse(WindowNostrBridge.awaitAvailable(timeoutMs = 200))
            assertFailsWith<Nip07Exception.NotAvailable> { WindowNostrBridge.getPublicKey() }
        }

    /** On a real clock: runTest's would run out the signer's timeout while JavaScript settles a promise. */
    private fun runSignerTest(block: suspend CoroutineScope.() -> Unit) = runTest { withContext(Dispatchers.Default, block) }

    @Test
    fun signsThroughTheExtension() =
        runSignerTest {
            val signed = me.sign<Event>(5, 1, arrayOf(arrayOf("t", "a")), "hi \uD83D\uDE80")
            install(me.pubKey, signed.toJson())

            val signer = NostrSignerNip07.connect(WindowNostrBridge)
            assertEquals(me.pubKey, signer.pubKey)
            val event = signer.sign<TextNoteEvent>(5, 1, arrayOf(arrayOf("t", "a")), "hi \uD83D\uDE80")
            assertEquals(signed.toJson(), event.toJson())
            // The extension got a plain object with NIP-07's four fields.
            assertEquals("""{"created_at":5,"kind":1,"tags":[["t","a"]],"content":"hi ${"\uD83D\uDE80"}"}""", received())
        }

    @Test
    fun passesTheArgumentsInOrder() =
        runTest {
            install(me.pubKey, "{}")
            assertEquals("44e:pk:text", WindowNostrBridge.nip44Encrypt("pk", "text"))
            assertEquals("44d:pk:text", WindowNostrBridge.nip44Decrypt("pk", "text"))
        }

    @Test
    fun aMissingNamespaceIsNotSupported() =
        runTest {
            install(me.pubKey, "{}")
            assertTrue(WindowNostrBridge.isAvailable())
            assertTrue(WindowNostrBridge.supports(Nip07Method.NIP44_ENCRYPT))
            assertFalse(WindowNostrBridge.supports(Nip07Method.NIP04_ENCRYPT))
            assertFailsWith<Nip07Exception.MethodNotSupported> { WindowNostrBridge.nip04Encrypt("pk", "text") }
        }

    @Test
    fun rejectionsKeepTheirMessage() =
        runSignerTest {
            for (how in listOf("reject-error", "reject-string", "throw")) {
                installFailing(how)
                assertEquals("User rejected", assertFailsWith<Nip07Exception.Failed> { WindowNostrBridge.getPublicKey() }.message)
                assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { NostrSignerNip07.connect(WindowNostrBridge) }
            }
        }

    @Test
    fun answersOfTheWrongTypeFail() =
        runTest {
            for (how in listOf("undefined", "null", "number", "object", "reject-undefined", "reject-hostile")) {
                installFailing(how)
                assertFailsWith<Nip07Exception.Failed>(how) { WindowNostrBridge.getPublicKey() }
            }
        }

    @Test
    fun anAnswerAfterACancellationIsIgnored() =
        runTest {
            installHeld()
            val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { WindowNostrBridge.getPublicKey() }
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { WindowNostrBridge.getPublicKey() }
            cancelled.cancel()
            release("late")
            assertEquals("late", waiting.await())
            assertTrue(cancelled.isCancelled)
        }

    @Test
    fun findsAnExtensionInjectedLate() =
        runTest {
            launch {
                delay(250)
                install(me.pubKey, "{}")
            }
            assertTrue(WindowNostrBridge.awaitAvailable())
        }
}

@OptIn(ExperimentalWasmJsInterop::class)
private fun uninstall(): Unit = js("(function () { delete globalThis.nostr; delete globalThis.nip07Received; delete globalThis.nip07Held; })()")

@OptIn(ExperimentalWasmJsInterop::class)
private fun received(): String = js("globalThis.nip07Received")

/** Has NIP-44 and no NIP-04, and only works when called as methods, like a class instance. */
@OptIn(ExperimentalWasmJsInterop::class)
private fun install(
    pubKey: String,
    signed: String,
): Unit =
    js(
        """(function () {
            globalThis.nostr = {
                key: pubKey,
                getPublicKey: function () { return Promise.resolve(this.key); },
                signEvent: function (event) {
                    globalThis.nip07Received = JSON.stringify(event);
                    return Promise.resolve(this.key ? JSON.parse(signed) : null);
                },
                nip44: {
                    prefix: '44',
                    encrypt: function (peer, text) { return Promise.resolve(this.prefix + 'e:' + peer + ':' + text); },
                    decrypt: function (peer, text) { return this.prefix + 'd:' + peer + ':' + text; }
                }
            };
        })()""",
    )

@OptIn(ExperimentalWasmJsInterop::class)
private fun installFailing(how: String): Unit =
    js(
        """(function () {
            globalThis.nostr = {
                signEvent: function () { return null; },
                getPublicKey: function () {
                    if (how === 'throw') throw new Error('User rejected');
                    if (how === 'reject-error') return Promise.reject(new Error('User rejected'));
                    if (how === 'reject-string') return Promise.reject('User rejected');
                    if (how === 'reject-undefined') return Promise.reject(undefined);
                    if (how === 'reject-hostile') return Promise.reject(Object.create(null));
                    if (how === 'null') return Promise.resolve(null);
                    if (how === 'number') return Promise.resolve(42);
                    if (how === 'object') return Promise.resolve({});
                    return Promise.resolve(undefined);
                }
            };
        })()""",
    )

@OptIn(ExperimentalWasmJsInterop::class)
private fun installHeld(): Unit =
    js(
        """(function () {
            globalThis.nip07Held = [];
            globalThis.nostr = {
                signEvent: function () { return null; },
                getPublicKey: function () { return new Promise(function (resolve) { globalThis.nip07Held.push(resolve); }); }
            };
        })()""",
    )

@OptIn(ExperimentalWasmJsInterop::class)
private fun release(answer: String): Unit = js("globalThis.nip07Held.forEach(function (resolve) { resolve(answer); })")
