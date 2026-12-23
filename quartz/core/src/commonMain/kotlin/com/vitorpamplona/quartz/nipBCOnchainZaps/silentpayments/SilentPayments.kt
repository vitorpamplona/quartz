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
package com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.quartz.utils.secp256k1.secp256k1Backend

/**
 * The sending half of BIP-352 silent payments: the Taproot output keys a payer creates for
 * [SilentPaymentAddress] recipients, from the private keys of the inputs it spends.
 *
 * Every step follows the BIP's `create_outputs`: the input private keys are summed (a Taproot
 * input's key negated when its output key has odd y), `input_hash` commits to the smallest
 * outpoint and the summed public key, the ECDH secret `input_hash·a·B_scan` is shared once per
 * scan key, and the k-th output for that scan key is `B_m + hash(secret || k)·G`.
 *
 * Receiving (scanning the chain for outputs) is not here.
 */
object SilentPayments {
    /** BIP-352's cap on outputs to one scan key in a transaction; a payment past it is refused. */
    const val K_MAX = 2323

    private const val TAG_INPUTS = "BIP0352/Inputs"
    private const val TAG_SHARED_SECRET = "BIP0352/SharedSecret"

    private val tagInputs by lazy { sha256(TAG_INPUTS.encodeToByteArray()) }
    private val tagSharedSecret by lazy { sha256(TAG_SHARED_SECRET.encodeToByteArray()) }

    /**
     * An input whose key counts towards a silent payment: P2TR key path, P2WPKH, P2SH-P2WPKH or
     * P2PKH with a compressed key. Deciding eligibility from the spent script is the caller's.
     *
     * @property txid The spent transaction's id, as displayed (big-endian hex).
     * @property vout The spent output's index.
     * @property privateKey The key that signs the input: for a Taproot input, the tweaked key.
     * @property isTaproot Whether the input spends a P2TR output, whose key BIP-352 takes with even y.
     */
    class Input(
        val txid: String,
        val vout: Long,
        val privateKey: ByteArray,
        val isTaproot: Boolean,
    )

    /**
     * The x-only output key for each of [recipients], in order, when spending [inputs].
     *
     * @param inputs The transaction's eligible inputs, whose keys count.
     * @param outpoints Every input the transaction spends, as (txid, vout), eligible or not:
     *        BIP-352 commits to the smallest of them all. Only [inputs] by default, which is right
     *        when every input is eligible.
     * @return null when the inputs' keys sum to zero (BIP-352: the payment cannot be made).
     * @throws IllegalArgumentException when [inputs] is empty or a scan key is paid more than
     *         [K_MAX] times.
     */
    fun outputKeys(
        recipients: List<SilentPaymentAddress>,
        inputs: List<Input>,
        outpoints: List<Pair<String, Long>> = inputs.map { it.txid to it.vout },
    ): List<ByteArray>? {
        require(inputs.isNotEmpty()) { "a silent payment needs at least one eligible input" }
        require(outpoints.isNotEmpty()) { "a silent payment spends at least one outpoint" }
        val a = sumPrivateKeys(inputs.map { inputPrivateKey(it) }) ?: return null
        val sumPubKey = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(a))
        val hash = inputHash(smallestOutpoint(outpoints), sumPubKey)
        val tweak = secp256k1Backend.privKeyTweakMul(hash, a)
        return outputKeysFromSecrets(recipients) { scanKey -> secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakMul(scanKey, tweak)) }
    }

    /**
     * The x-only output key for each of [recipients] when a wallet spends [outpoints] that all pay
     * the one Taproot key whose ECDH share is [ecdhShare] (see [walletEcdhShare]). This is the path
     * a signer that keeps its key takes: `a` is `n` times the one key, so the secret is
     * `(input_hash·n)·share`, and [ecdhShare] is the only step that needs the key.
     *
     * @param walletOutputKey The wallet's 32-byte x-only Taproot output key.
     * @return null when the inputs' keys sum to zero, which a nonzero key times a count below the
     *         group order never does.
     */
    suspend fun outputKeysForWallet(
        recipients: List<SilentPaymentAddress>,
        outpoints: List<Pair<String, Long>>,
        walletOutputKey: ByteArray,
        ecdhShare: suspend (scanKey: ByteArray) -> ByteArray,
    ): List<ByteArray>? {
        require(outpoints.isNotEmpty()) { "a silent payment needs at least one input" }
        require(walletOutputKey.size == 32) { "wallet output key must be 32 bytes" }
        val count = scalar(outpoints.size.toLong())
        // Each input contributes the output key with even y: A = n·P.
        val evenKey = byteArrayOf(0x02) + walletOutputKey
        val sumPubKey = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakMul(evenKey, count))
        val hash = inputHash(smallestOutpoint(outpoints), sumPubKey)
        val tweak = secp256k1Backend.privKeyTweakMul(hash, count)

        val shares = HashMap<String, ByteArray>()
        recipients.forEach { r ->
            val id = r.scanKey.contentToString()
            if (id !in shares) shares[id] = ecdhShare(r.scanKey)
        }
        return outputKeysFromSecrets(recipients) { scanKey ->
            val share = shares.getValue(scanKey.contentToString())
            secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakMul(share, tweak))
        }
    }

    /**
     * BIP-352's ECDH share of a NIP-BC wallet: `d·B_scan`, where `d` is the private key of the
     * Taproot output [internalPrivateKey]'s public key derives (BIP-341 key-path tweak), negated
     * when that output key has odd y. Compressed, 33 bytes.
     */
    fun walletEcdhShare(
        internalPrivateKey: ByteArray,
        scanKey: ByteArray,
    ): ByteArray {
        require(scanKey.size == 33) { "scan key must be a 33-byte compressed point" }
        val key = inputPrivateKey(Input("", 0, TaprootAddress.tweakSecretKey(internalPrivateKey), isTaproot = true))
        return secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakMul(scanKey, key))
    }

    /** A Taproot input's key, negated when its public key has odd y; any other input's as is. */
    @InternalQuartzApi
    fun inputPrivateKey(input: Input): ByteArray {
        require(input.privateKey.size == 32) { "private keys are 32 bytes" }
        if (!input.isTaproot) return input.privateKey
        val pub = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(input.privateKey))
        return if (pub[0].toInt() == 0x03) secp256k1Backend.privKeyNegate(input.privateKey) else input.privateKey
    }

    /**
     * The sum of [keys] modulo the group order, or null when it is zero. A running sum may pass
     * through zero (libsecp256k1 refuses a zero result), so a zero is carried as null and the next
     * key starts the sum again.
     */
    @InternalQuartzApi
    fun sumPrivateKeys(keys: List<ByteArray>): ByteArray? {
        var sum: ByteArray? = null
        keys.forEach { key ->
            val current = sum
            sum =
                if (current == null) {
                    key
                } else {
                    try {
                        secp256k1Backend.privKeyTweakAdd(current, key)
                    } catch (_: Exception) {
                        // Both are valid keys, so the only failure is a zero sum.
                        null
                    }
                }
        }
        return sum
    }

    /** The 36-byte serialized outpoint (txid in wire byte order, vout little-endian) that sorts first. */
    internal fun smallestOutpoint(outpoints: List<Pair<String, Long>>): ByteArray =
        outpoints
            .map { (txid, vout) ->
                val out = ByteArray(36)
                txid.hexToByteArray().reversedArray().copyInto(out, 0)
                for (i in 0 until 4) out[32 + i] = ((vout ushr (8 * i)) and 0xFF).toByte()
                out
            }.minWith { x, y -> compareUnsigned(x, y) }

    /** `hash_BIP0352/Inputs(outpoint_L || A)`. */
    internal fun inputHash(
        smallestOutpoint: ByteArray,
        sumPubKey: ByteArray,
    ): ByteArray = taggedHash(tagInputs, smallestOutpoint + sumPubKey)

    private fun outputKeysFromSecrets(
        recipients: List<SilentPaymentAddress>,
        sharedSecretFor: (scanKey: ByteArray) -> ByteArray,
    ): List<ByteArray> {
        // Outputs to one scan key share its secret and count k up from 0, in the order given.
        val secrets = HashMap<String, ByteArray>()
        val counters = HashMap<String, Int>()
        return recipients.map { r ->
            val id = r.scanKey.contentToString()
            val secret = secrets.getOrPut(id) { sharedSecretFor(r.scanKey) }
            val k = counters[id] ?: 0
            require(k < K_MAX) { "more than $K_MAX outputs to one silent payment scan key" }
            counters[id] = k + 1

            val t = taggedHash(tagSharedSecret, secret + ser32(k))
            secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakAdd(r.spendKey, t)).copyOfRange(1, 33)
        }
    }

    private fun taggedHash(
        tag: ByteArray,
        data: ByteArray,
    ): ByteArray = sha256(tag + tag + data)

    private fun ser32(k: Int): ByteArray = byteArrayOf((k ushr 24).toByte(), (k ushr 16).toByte(), (k ushr 8).toByte(), k.toByte())

    private fun scalar(n: Long): ByteArray {
        require(n > 0) { "count must be positive" }
        val out = ByteArray(32)
        for (i in 0 until 8) out[31 - i] = ((n ushr (8 * i)) and 0xFF).toByte()
        return out
    }

    private fun compareUnsigned(
        x: ByteArray,
        y: ByteArray,
    ): Int {
        for (i in x.indices) {
            val c = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
            if (c != 0) return c
        }
        return 0
    }
}
