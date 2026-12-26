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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class NostrSignerNip07Test {
    private val me = NostrSignerInternal(KeyPair())
    private val other = NostrSignerInternal(KeyPair())
    private val peer = NostrSignerInternal(KeyPair())
    private val extension = FakeNip07Bridge(me)
    private val signer = NostrSignerNip07(me.pubKey, extension)

    private val tags = arrayOf(arrayOf("t", "nostr"), arrayOf("p", peer.pubKey))

    private suspend fun signNote(content: String = "hello \"world\"\n\uD83D\uDE80") = signer.sign<TextNoteEvent>(1_700_000_000, 1, tags, content)

    private suspend fun assertRefusesToSign(answer: String) {
        extension.answers = mapOf(Nip07Method.SIGN_EVENT to answer)
        assertFailsWith<SignerExceptions.CouldNotPerformException> { signNote("hello") }
    }

    private suspend inline fun assertAccountChanged(crossinline block: suspend () -> Unit) {
        val error = assertFailsWith<SignerExceptions.CouldNotPerformException> { block() }
        val cause = assertIs<Nip07Exception.AccountChanged>(error.cause)
        assertEquals(me.pubKey, cause.expected)
        assertEquals(other.pubKey, cause.actual)
    }

    @Test
    fun connectAsksForTheAccount() =
        runTest {
            extension.answers = mapOf(Nip07Method.GET_PUBLIC_KEY to me.pubKey.uppercase())
            assertEquals(me.pubKey, NostrSignerNip07.connect(extension).pubKey)
        }

    @Test
    fun connectRefusesWhatIsNotAKey() =
        runTest {
            for (answer in listOf("", "npub1abc", "z".repeat(64), me.pubKey.drop(1))) {
                extension.answers = mapOf(Nip07Method.GET_PUBLIC_KEY to answer)
                assertFailsWith<SignerExceptions.CouldNotPerformException> { NostrSignerNip07.connect(extension) }
            }
        }

    @Test
    fun signsWhatWasAsked() =
        runTest {
            val event = signNote()
            assertIs<TextNoteEvent>(event)
            assertTrue(event.verify())
            assertEquals(me.pubKey, event.pubKey)
            assertEquals(listOf(Nip07Method.SIGN_EVENT), extension.calls)

            // Only what NIP-07 sends: the extension fills in the id, pubkey and sig.
            signer.sign<TextNoteEvent>(5, 1, arrayOf(arrayOf("t", "a")), "b")
            assertEquals("""{"created_at":5,"kind":1,"tags":[["t","a"]],"content":"b"}""", extension.lastTemplate)
        }

    @Test
    fun refusesAnEventOtherThanTheOneAsked() =
        runTest {
            assertRefusesToSign(me.sign<Event>(1_700_000_001, 1, tags, "hello").toJson())
            assertRefusesToSign(me.sign<Event>(1_700_000_000, 7, tags, "hello").toJson())
            assertRefusesToSign(me.sign<Event>(1_700_000_000, 1, tags + arrayOf(arrayOf("client", "x")), "hello").toJson())
            assertRefusesToSign(me.sign<Event>(1_700_000_000, 1, tags, "bye").toJson())
        }

    @Test
    fun refusesAnEventWithABadIdOrSignature() =
        runTest {
            val good = me.sign<Event>(1_700_000_000, 1, tags, "hello")
            val another = me.sign<Event>(1_700_000_000, 1, tags, "bye")
            assertRefusesToSign(good.toJson().replace(good.sig, another.sig))
            assertRefusesToSign(good.toJson().replace(good.id, another.id))
            // Claims to be us, signed by someone else.
            val theirs = other.sign<Event>(1_700_000_000, 1, tags, "hello")
            assertRefusesToSign(theirs.toJson().replace(theirs.pubKey, me.pubKey))
        }

    @Test
    fun refusesWhatIsNotAnEvent() =
        runTest {
            for (answer in listOf("", "null", "{}", "[]", "nonsense", """{"kind":1}""")) assertRefusesToSign(answer)
        }

    @Test
    fun aSwitchedAccountIsAnError() =
        runTest {
            val fromPeer04 = peer.nip04Encrypt("hi", me.pubKey)
            val fromPeer44 = peer.nip44Encrypt("hi", me.pubKey)
            extension.account = other

            assertAccountChanged { signNote() }
            assertAccountChanged { signer.nip04Encrypt("hi", me.pubKey) }
            assertAccountChanged { signer.nip44Encrypt("hi", me.pubKey) }
            assertFailsWith<SignerExceptions> { signer.nip04Decrypt(fromPeer04, peer.pubKey) }
            assertAccountChanged { signer.nip44Decrypt(fromPeer44, peer.pubKey) }

            // A NIP-04 decryption under the wrong key that happens to look like text.
            extension.answers = mapOf(Nip07Method.NIP04_DECRYPT to "garbage")
            assertAccountChanged { signer.nip04Decrypt(fromPeer04, peer.pubKey) }

            assertEquals(other.pubKey, signer.getPublicKey())
            assertEquals(me.pubKey, signer.pubKey)
        }

    @Test
    fun anAccountSwitchedWhileThePromptIsOpenIsAnError() =
        runTest {
            extension.before = { if (it == Nip07Method.NIP44_ENCRYPT) extension.account = other }
            assertAccountChanged { signer.nip44Encrypt("hi", me.pubKey) }
        }

    @Test
    fun encryptsAndDecrypts() =
        runTest {
            assertEquals("hi", peer.nip04Decrypt(signer.nip04Encrypt("hi", peer.pubKey), me.pubKey))
            assertEquals("hi", peer.nip44Decrypt(signer.nip44Encrypt("hi", peer.pubKey), me.pubKey))
            assertEquals("hi", signer.nip04Decrypt(peer.nip04Encrypt("hi", me.pubKey), peer.pubKey))
            assertEquals("hi", signer.nip44Decrypt(peer.nip44Encrypt("hi", me.pubKey), peer.pubKey))
        }

    @Test
    fun blankInputNeverReachesTheExtension() =
        runTest {
            assertEquals("", signer.nip04Encrypt("", peer.pubKey))
            assertEquals("", signer.nip44Encrypt("", peer.pubKey))
            assertFailsWith<SignerExceptions.NothingToDecrypt> { signer.nip04Decrypt("", peer.pubKey) }
            assertFailsWith<SignerExceptions.NothingToDecrypt> { signer.nip44Decrypt("", peer.pubKey) }
            assertTrue(extension.calls.isEmpty())
        }

    @Test
    fun plaintextIsNotTakenForACiphertext() =
        runTest {
            extension.answers = mapOf(Nip07Method.NIP04_ENCRYPT to "secret", Nip07Method.NIP44_ENCRYPT to "secret")
            assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.nip04Encrypt("secret", peer.pubKey) }
            assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.nip44Encrypt("secret", peer.pubKey) }
        }

    @Test
    fun missingOptionalMethodsAreUnsupported() =
        runTest {
            extension.missing = Nip07Method.entries.filter { it.namespace != null }.toSet()
            assertTrue(extension.isAvailable())
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.nip04Encrypt("hi", peer.pubKey) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.nip04Decrypt("hi", peer.pubKey) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.nip44Encrypt("hi", peer.pubKey) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.nip44Decrypt("hi", peer.pubKey) }
            assertTrue(signNote().verify())
        }

    @Test
    fun noExtensionIsSignerNotFound() =
        runTest {
            extension.missing = Nip07Method.entries.toSet()
            assertFailsWith<SignerExceptions.SignerNotFoundException> { signNote() }
            assertFailsWith<SignerExceptions.SignerNotFoundException> { NostrSignerNip07.connect(extension) }
        }

    @Test
    fun refusalsAreToldFromFailures() =
        runTest {
            for (text in listOf("nos2x: denied", "User rejected", "Prompt was closed", "Request cancelled by user")) {
                extension.before = { throw Nip07Exception.Failed(text) }
                val error = assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> { signNote() }
                assertTrue(text in error.message!!)
            }
            for (text in listOf("invalid MAC", "no private key found", "undefined")) {
                extension.before = { throw Nip07Exception.Failed(text) }
                assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.nip44Decrypt("hi", peer.pubKey) }
            }
            extension.before = { throw IllegalStateException("bug") }
            assertFailsWith<SignerExceptions.CouldNotPerformException> { signNote() }
        }

    @Test
    fun aPromptNobodyAnswersTimesOut() =
        runTest {
            extension.before = { awaitCancellation() }
            assertFailsWith<SignerExceptions.TimedOutException> { signNote() }
            assertEquals(NostrSignerNip07.DEFAULT_TIMEOUT_MS, currentTime)
        }

    @Test
    fun theCallersOwnTimeoutStaysACancellation() =
        runTest {
            extension.before = { awaitCancellation() }
            assertFailsWith<TimeoutCancellationException> { withTimeout(10) { signNote() } }
        }

    @Test
    fun anOpenOrCancelledPromptHoldsNothingUp() =
        runTest {
            val prompt = CompletableDeferred<Unit>()
            extension.before = { if (it == Nip07Method.SIGN_EVENT) prompt.await() }

            val waiting = async { signNote() }
            val cancelled = launch { signNote() }
            runCurrent()

            // Goes through while two prompts are open.
            assertEquals("hi", signer.nip44Decrypt(peer.nip44Encrypt("hi", me.pubKey), peer.pubKey))

            cancelled.cancel()
            runCurrent()
            assertTrue(cancelled.isCancelled)

            prompt.complete(Unit)
            assertTrue(waiting.await().verify())
            assertTrue(signNote().verify())
        }

    @Test
    fun anUnsignedPrivateZapIsNeverSignedInTheOpen() =
        runTest {
            val privateZap = arrayOf(arrayOf("p", peer.pubKey), arrayOf("anon", ""))
            assertFailsWith<SignerExceptions.UnsupportedMethodException> {
                signer.sign<ZapRequestEvent>(1, ZapRequestEvent.KIND, privateZap, "")
            }
            assertTrue(extension.calls.isEmpty())
        }

    @Test
    fun opensThePrivateZapsItReceived() =
        runTest {
            suspend fun zap(to: String) = peer.sign<ZapRequestEvent>(1, ZapRequestEvent.KIND, arrayOf(arrayOf("p", to), arrayOf("anon", "")), "thanks")

            val opened: PrivateZapEvent = signer.decryptZapEvent(zap(me.pubKey))
            assertEquals("thanks", opened.content)
            assertEquals(peer.pubKey, opened.pubKey)
            assertFailsWith<SignerExceptions.CouldNotPerformException> { signer.decryptZapEvent(zap(other.pubKey)) }
        }

    @Test
    fun whatNip07HasNoFunctionForIsUnsupported() =
        runTest {
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.deriveKey(me.pubKey) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { signer.signPsbt("70736274ff") }
            assertFalse(signer.supportsSilentPayments())
        }

    private fun TestScope.injectAfter(ms: Long) {
        extension.missing = Nip07Method.entries.toSet()
        launch {
            delay(ms)
            extension.missing = emptySet()
        }
    }

    @Test
    fun waitsForALateExtension() =
        runTest {
            injectAfter(450)
            assertFalse(extension.isAvailable())
            assertTrue(extension.awaitAvailable(timeoutMs = 1_000, pollMs = 100))
            assertEquals(500, currentTime)
            assertTrue(extension.calls.isEmpty())
        }

    @Test
    fun aRequestWaitsForALateExtension() =
        runTest {
            injectAfter(500)
            assertEquals(me.pubKey, signNote().pubKey)
        }

    @Test
    fun stopsWaitingForAnExtension() =
        runTest {
            injectAfter(5_000)
            assertFalse(extension.awaitAvailable(timeoutMs = 1_000, pollMs = 100))
            assertEquals(1_000, currentTime)
        }
}
