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
package com.vitorpamplona.quartz.nip01Core.signers

import com.vitorpamplona.quartz.experimental.decoupling.EncryptionKeyDerivation
import com.vitorpamplona.quartz.experimental.decoupling.deriveEncryptionKey
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip57Zaps.PrivateZapEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapDecryptingSigner
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.decryptPrivateZap
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.signOnchainPsbt
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPayments
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.supportsSilentPaymentShare
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * The app features that used to be `NostrSigner` members (zap decryption, key derivation, PSBT
 * signing, silent payment shares) as extensions that find who answers them: a capability the
 * signer, or the signer a decorator wraps, implements; else the local key; else, until 3.0.0,
 * the deprecated member a signer compiled against an older 2.x overrides.
 */
class NostrSignerCapabilityTest {
    private val privKey = "0000000000000000000000000000000000000000000000000000000000000007".hexToByteArray()
    private val local = NostrSignerInternal(KeyPair(privKey))
    private val readOnly = NostrSignerInternal(KeyPair(pubKey = local.keyPair.pubKey))
    private val bob = NostrSignerInternal(KeyPair("0000000000000000000000000000000000000000000000000000000000000009".hexToByteArray()))
    private val relay = RelayUrlNormalizer.normalize("wss://relay.example.com")

    // Any x-only pubkey lifts to a point with even y: 02 || x is a valid compressed scan key.
    private val scanKey = ("02" + bob.pubKey).hexToByteArray()
    private val nonce = "ab".repeat(32)

    /** A decorator written against this minor: it names its inner signer and forwards nothing else. */
    private class Decorator(
        val inner: NostrSigner,
    ) : NostrSigner(inner.pubKey) {
        override fun decoratedSigner(): NostrSigner = inner

        override fun isWriteable() = inner.isWriteable()

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T = inner.sign(createdAt, kind, tags, content)

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip04Decrypt(ciphertext, fromPublicKey)

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = inner.nip44Decrypt(ciphertext, fromPublicKey)

        override fun hasForegroundSupport() = inner.hasForegroundSupport()
    }

    /** A signer with no key and no capability, as a new third-party signer may be. */
    private open class Bare(
        pubKey: HexKey,
    ) : NostrSigner(pubKey) {
        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T = throw SignerExceptions.UnsupportedMethodException("sign")

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = plaintext

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = ciphertext

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: HexKey,
        ) = plaintext

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: HexKey,
        ) = ciphertext

        override fun hasForegroundSupport() = false
    }

    /** A signer written against 2.38 or older: it overrides the members, which were abstract. */
    private class OldStyle(
        pubKey: HexKey,
        val zap: PrivateZapEvent,
    ) : Bare(pubKey) {
        @Deprecated("Overrides the deprecated member, as a signer compiled against 2.38 does")
        override suspend fun decryptZapEvent(event: ZapRequestEvent) = zap

        @Deprecated("Overrides the deprecated member, as a signer compiled against 2.38 does")
        override suspend fun deriveKey(nonce: HexKey) = "derived:$nonce"

        @Deprecated("Overrides the deprecated member, as a signer compiled against 2.38 does")
        override suspend fun signPsbt(psbtHex: String) = "signed:$psbtHex"

        @Deprecated("Overrides the deprecated member, as a signer compiled against 2.38 does")
        override fun supportsSilentPayments() = true

        @Deprecated("Overrides the deprecated member, as a signer compiled against 2.38 does")
        override suspend fun silentPaymentEcdhShare(scanKey: ByteArray) = byteArrayOf(7)
    }

    /** A remote signer that answers over its own protocol. */
    private class Answering(
        pubKey: HexKey,
        val zap: PrivateZapEvent,
    ) : Bare(pubKey),
        ZapDecryptingSigner,
        KeyDerivingSigner,
        OnchainPsbtSigner,
        SilentPaymentSigner {
        override suspend fun decryptPrivateZap(event: ZapRequestEvent) = zap

        override suspend fun deriveEncryptionKey(nonce: HexKey) = "remote:$nonce"

        override suspend fun signOnchainPsbt(psbtHex: String) = "remote:$psbtHex"

        override suspend fun silentPaymentShare(scanKey: ByteArray) = byteArrayOf(9)
    }

    private suspend fun privateZapToBob() = ZapRequestEvent.create(bob.pubKey, setOf(relay), local, "psst", ZapReceiptEvent.ZapType.PRIVATE)

    @Test
    fun theLocalKeyAnswersEveryFeature() =
        runTest {
            val zap = privateZapToBob()
            assertEquals("psst", local.decryptPrivateZap(zap).content)
            assertEquals("psst", bob.decryptPrivateZap(zap).content)

            assertEquals(EncryptionKeyDerivation.derivePrivateKey(privKey, nonce.hexToByteArray()).toHexKey(), local.deriveEncryptionKey(nonce))

            assertTrue(local.supportsSilentPaymentShare())
            assertContentEquals(SilentPayments.walletEcdhShare(privKey, scanKey), local.silentPaymentShare(scanKey))
        }

    @Test
    fun aReadOnlyLocalSignerRefuses() =
        runTest {
            assertFalse(readOnly.supportsSilentPaymentShare())
            assertFailsWith<SignerExceptions.ReadOnlyException> { readOnly.silentPaymentShare(scanKey) }
            assertFailsWith<SignerExceptions.ReadOnlyException> { readOnly.signOnchainPsbt("00") }
            assertFailsWith<SignerExceptions.ReadOnlyException> { readOnly.deriveEncryptionKey(nonce) }
        }

    @Test
    fun theOldMembersDelegateToTheNewCalls() =
        runTest {
            val zap = privateZapToBob()
            @Suppress("DEPRECATION")
            assertEquals(local.decryptPrivateZap(zap).id, local.decryptZapEvent(zap).id)
            @Suppress("DEPRECATION")
            assertEquals(local.deriveEncryptionKey(nonce), local.deriveKey(nonce))
            @Suppress("DEPRECATION")
            assertTrue(local.supportsSilentPayments())
            @Suppress("DEPRECATION")
            assertContentEquals(local.silentPaymentShare(scanKey), local.silentPaymentEcdhShare(scanKey))
        }

    @Test
    fun aDecoratorReachesItsInnerSignersKeyAndCapabilities() =
        runTest {
            val decorated = Decorator(Decorator(local))
            assertSame(local, decorated.capability<NostrSignerInternal>())
            assertEquals("psst", decorated.decryptPrivateZap(privateZapToBob()).content)
            assertEquals(local.deriveEncryptionKey(nonce), decorated.deriveEncryptionKey(nonce))
            assertTrue(decorated.supportsSilentPaymentShare())
            assertContentEquals(local.silentPaymentShare(scanKey), decorated.silentPaymentShare(scanKey))

            val answering = Answering(bob.pubKey, local.decryptPrivateZap(privateZapToBob()))
            assertEquals("remote:00", Decorator(answering).signOnchainPsbt("00"))
            // The old member of a decorator that no longer overrides it reaches the inner signer too.
            @Suppress("DEPRECATION")
            assertEquals("remote:00", Decorator(answering).signPsbt("00"))
        }

    @Test
    fun aSignerAnswersFromItsOwnProtocol() =
        runTest {
            val zap = local.decryptPrivateZap(privateZapToBob())
            val answering = Answering(bob.pubKey, zap)
            assertSame(zap, answering.decryptPrivateZap(privateZapToBob()))
            assertEquals("remote:$nonce", (answering as NostrSigner).deriveEncryptionKey(nonce))
            assertEquals("remote:00", (answering as NostrSigner).signOnchainPsbt("00"))
            assertTrue((answering as NostrSigner).supportsSilentPaymentShare())
            assertContentEquals(byteArrayOf(9), (answering as NostrSigner).silentPaymentShare(scanKey))
            assertNull(answering.capability<NostrSignerInternal>())

            // Its old members, which it no longer overrides, give the same answers.
            @Suppress("DEPRECATION")
            assertSame(zap, answering.decryptZapEvent(privateZapToBob()))
            @Suppress("DEPRECATION")
            assertEquals("remote:00", answering.signPsbt("00"))
        }

    @Test
    fun aSignerCompiledAgainstAnOlderMinorKeepsItsOverrides() =
        runTest {
            val zap = local.decryptPrivateZap(privateZapToBob())
            val old = OldStyle(bob.pubKey, zap)
            assertSame(zap, old.decryptPrivateZap(privateZapToBob()))
            assertEquals("derived:$nonce", old.deriveEncryptionKey(nonce))
            assertEquals("signed:00", old.signOnchainPsbt("00"))
            assertTrue(old.supportsSilentPaymentShare())
            assertContentEquals(byteArrayOf(7), old.silentPaymentShare(scanKey))

            // Wrapped in a decorator that names it, its overrides still answer.
            assertEquals("signed:00", Decorator(old).signOnchainPsbt("00"))
            assertTrue(Decorator(old).supportsSilentPaymentShare())
            assertSame(zap, Decorator(old).decryptPrivateZap(privateZapToBob()))
        }

    @Test
    fun aSignerWithNeitherSaysItCannot() =
        runTest {
            val bare = Bare(bob.pubKey)
            assertFalse(bare.supportsSilentPaymentShare())
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { bare.silentPaymentShare(scanKey) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { bare.signOnchainPsbt("00") }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { bare.deriveEncryptionKey(nonce) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { bare.decryptPrivateZap(privateZapToBob()) }
            assertFailsWith<SignerExceptions.UnsupportedMethodException> { Decorator(bare).signOnchainPsbt("00") }
        }
}
