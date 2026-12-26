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
package com.vitorpamplona.quartz.nip01Core.signers.caches

import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip07BrowserSigner.Nip07Exception
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.concurrent.atomics.AtomicInt
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.atomics.plusAssign
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalAtomicApi::class)
class DecryptCacheTest {
    /** Stands in for a remote or app signer: each decrypt is a slow round trip. */
    private class CountingCache(
        signer: NostrSigner,
    ) : DecryptCache<String, String>(signer) {
        val calls = AtomicInt(0)

        override suspend fun decryptAndParse(
            event: String,
            signer: NostrSigner,
        ): String {
            calls += 1
            delay(50)
            return "plain:$event"
        }
    }

    @Test
    fun concurrentDecryptsOfOneEventAskTheSignerOnce() =
        runTest {
            val cache = CountingCache(NostrSignerInternal(KeyPair()))
            val results =
                withContext(Dispatchers.Default) {
                    List(8) { async { cache.decrypt("x") } }.awaitAll()
                }
            assertEquals(List(8) { "plain:x" }, results)
            assertEquals(1, cache.calls.load(), "signer round trips")
            assertEquals("plain:x", cache.decrypt("x"))
            assertEquals(1, cache.calls.load())
        }

    /** The first call hangs until cancelled; later calls answer at once. */
    private class HangFirstCache(
        signer: NostrSigner,
    ) : DecryptCache<String, String>(signer) {
        val calls = AtomicInt(0)
        val firstStarted = CompletableDeferred<Unit>()

        override suspend fun decryptAndParse(
            event: String,
            signer: NostrSigner,
        ): String {
            calls += 1
            if (calls.load() == 1) {
                firstStarted.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
            return "plain:$event"
        }
    }

    @Test
    fun aCancelledCallerDoesNotPoisonTheCache() =
        runTest {
            val cache = HangFirstCache(NostrSignerInternal(KeyPair()))
            val first = launch { cache.decrypt("x") }
            cache.firstStarted.await()
            val second = async { cache.decrypt("x") }
            first.cancelAndJoin()
            assertEquals("plain:x", second.await(), "the waiting caller decrypts after the leader is cancelled")
            assertEquals("plain:x", cache.decrypt("x"))
        }

    private class FailingCache(
        signer: NostrSigner,
        val failure: Exception,
    ) : DecryptCache<String, String>(signer) {
        override suspend fun decryptAndParse(
            event: String,
            signer: NostrSigner,
        ): String = throw failure
    }

    @Test
    fun aSwitchedBrowserExtensionCanBeTriedAgain() =
        runTest {
            val keys = NostrSignerInternal(KeyPair())
            val switched = FailingCache(keys, SignerExceptions.CouldNotPerformException("other account", Nip07Exception.AccountChanged(keys.pubKey, KeyPair().pubKey.toHexKey())))
            assertNull(switched.decrypt("x"))
            assertIs<CacheResults.CanTryAgain<String>>(switched.cache)

            val undecryptable = FailingCache(keys, SignerExceptions.CouldNotPerformException("no"))
            assertNull(undecryptable.decrypt("x"))
            assertIs<CacheResults.DontTryAgain<String>>(undecryptable.cache)
        }
}
