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

import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip07BrowserSigner.Nip07Exception
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi

@OptIn(ExperimentalAtomicApi::class)
abstract class DecryptCache<I : Any, T : Any>(
    val signer: NostrSigner,
) {
    val dontTryAgain = CacheResults.DontTryAgain<T>()

    /** Written by whichever thread finishes a decrypt and read by every caller: volatile. */
    @Volatile
    var cache: CacheResults<T> = CacheResults.CanTryAgain(0)

    /**
     * One decrypt in flight per cache: callers that arrive while one runs wait for it to settle
     * instead of each asking the signer, which for a NIP-46 bunker or a NIP-55 app is a round
     * trip, and can be a prompt, per call. Set only while one runs: an app keeps thousands of
     * these (one per DM), and a Mutex each was ~250 B of locks that are almost never contended.
     */
    private val inFlight = AtomicReference<CompletableDeferred<Unit>?>(null)

    fun preload(result: T) {
        cache = CacheResults.Success(result)
    }

    abstract suspend fun decryptAndParse(
        event: I,
        signer: NostrSigner,
    ): T

    private suspend fun performDecrypt(input: I): T? {
        try {
            val response = decryptAndParse(input, signer)
            cache = CacheResults.Success(response)
            return response
        } catch (e: SignerExceptions.ReadOnlyException) {
            // Log.w("DecryptCache", "Read only user", e)
            // ciphertext is blank. Cancels everything.
            cache = dontTryAgain
        } catch (e: SignerExceptions.NothingToDecrypt) {
            Log.w("DecryptCache", "Nothing to decrypt", e)
            // ciphertext is blank. Cancels everything.
            cache = dontTryAgain
        } catch (e: SignerExceptions.AutomaticallyUnauthorizedException) {
            Log.w("DecryptCache", "NothAutomaticallyUnauthorizedException", e)
            // User has rejected this permission. Don't try again.
            cache = dontTryAgain
        } catch (e: SignerExceptions.ManuallyUnauthorizedException) {
            Log.w("DecryptCache", "ManuallyUnauthorizedException", e)
            // User has rejected this permission. Don't try again.
            cache = CacheResults.CanTryAgain<T>(TimeUtils.tenSecondsFromNow())
        } catch (e: SignerExceptions.TimedOutException) {
            Log.w("DecryptCache", "TimedOutException", e)
            // User has did not reply to the approval request. Ignore until later time.
            cache = CacheResults.CanTryAgain<T>(TimeUtils.tenSecondsFromNow())
        } catch (e: SignerExceptions.CouldNotPerformException) {
            // Log.w("DecryptCache", "CouldNotPerformException", e)
            // Decryption failed. This key might not be able to decrypt anything. Don't try again,
            // unless it was another key: the user can switch their browser extension back.
            cache = if (e.cause is Nip07Exception.AccountChanged) CacheResults.CanTryAgain(TimeUtils.tenSecondsFromNow()) else dontTryAgain
        } catch (e: SignerExceptions.SignerNotFoundException) {
            Log.w("DecryptCache", "SignerNotFoundException", e)
            // Signer app was deleted. Not sure what to to. It should probably log off.
            cache = dontTryAgain
        } catch (e: SignerExceptions.RunningOnBackgroundWithoutAutomaticPermissionException) {
            Log.w("DecryptCache", "RunningOnBackgroundWithoutAutomaticPermissionException", e)
            // App received a notifications, asked the signer to decrypt but the permission was not automatic.
            // It needs the interface but does not have it. It needs to wait for an activity.
            cache = CacheResults.NeedsForegroundActivityToTryAgain<T>(TimeUtils.tenSecondsFromNow())
        } catch (e: CancellationException) {
            // The caller went away, not the signer: leave the cache for the next caller.
            throw e
        } catch (e: IllegalStateException) {
            Log.w("DecryptCache", "IllegalStateException", e)
            cache = dontTryAgain
        } catch (e: IllegalArgumentException) {
            Log.w("DecryptCache", "IllegalArgumentException", e)
            cache = dontTryAgain
        }
        return null
    }

    fun cached(): T? {
        val cachedResult = cache
        return if (cachedResult is CacheResults.Success<T>) {
            cachedResult.value
        } else {
            null
        }
    }

    suspend fun decrypt(input: I): T? {
        val cachedResult = cache
        return when (cachedResult) {
            is CacheResults.Success<T> -> cachedResult.value
            is CacheResults.DontTryAgain -> null
            else -> if (shouldTry(cachedResult)) decryptOnce(input) else null
        }
    }

    private fun shouldTry(state: CacheResults<T>): Boolean =
        when (state) {
            is CacheResults.Success<T> -> false
            is CacheResults.DontTryAgain -> false
            is CacheResults.CanTryAgain -> TimeUtils.now() > state.after
            is CacheResults.NeedsForegroundActivityToTryAgain<*> -> TimeUtils.now() > state.after && signer.hasForegroundSupport()
        }

    /**
     * Decrypts unless another caller already is, re-reading [cache] each time: the caller ahead
     * may have settled it. When it was cancelled instead, the cache is unchanged and the next
     * waiter takes its place.
     */
    private suspend fun decryptOnce(input: I): T? {
        while (true) {
            val current = cache
            if (current is CacheResults.Success<T>) return current.value
            if (!shouldTry(current)) return null
            val running = inFlight.load()
            if (running != null) {
                running.await()
                continue
            }
            val mine = CompletableDeferred<Unit>()
            if (!inFlight.compareAndSet(null, mine)) continue
            try {
                return performDecrypt(input)
            } finally {
                inFlight.store(null)
                mine.complete(Unit)
            }
        }
    }
}
