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
package com.vitorpamplona.quartz.nip01Core.relay.server.policies

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.validate.ZapReceiptValidator
import com.vitorpamplona.quartz.nip60Cashu.bdhke.Bdhke
import com.vitorpamplona.quartz.nip60Cashu.mintApi.DleqProofDto
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PK
import com.vitorpamplona.quartz.nip61Nutzaps.nutzap.NutzapEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidation
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.verify.Bolt12ZapValidator
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/**
 * What a relay's owner published that lets a stranger's payment prove itself: the `nostrPubkey`
 * of the LNURL provider behind their `lud16`/`lud06` ([zapProviders]), the BOLT12 offers of their
 * kind 10058 ([bolt12Offers]), and the P2PK key and mints of their kind 10019 ([nutzapKey],
 * [nutzapMints], each mint's keysets as `keyset id → amount → mint pubkey`, fetched from its
 * `/v1/keys`). The relay's operator loads these; [OwnerPayments] only reads them.
 */
class OwnerPaymentSettings(
    val zapProviders: Set<HexKey> = emptySet(),
    val bolt12Offers: Set<String> = emptySet(),
    val nutzapKey: HexKey? = null,
    val nutzapMints: Map<String, Map<String, Map<String, String>>> = emptyMap(),
)

/** What [OwnerPayments.check] makes of an event that tags the owner. */
sealed interface PaymentVerdict {
    /** Not a payment kind, or a payment to someone else. */
    data object NotAPayment : PaymentVerdict

    /** A payment kind whose proof doesn't check out here: judge it by its sender instead. */
    data object Unproven : PaymentVerdict

    /** Proven paid to the owner. */
    data object Paid : PaymentVerdict

    /** A payment already counted, in another event. */
    data object Duplicate : PaymentVerdict

    /** Needs a lookup that can't run inside a policy (an on-chain transaction): verify it later. */
    data object Pending : PaymentVerdict
}

/**
 * Proves, without a network call, that a stranger's event is a payment to [owner], so a relay
 * can take paid events from outside its web of trust: paying is the spam filter. Each proof
 * leans on something the owner published ([settings]), never on the payer:
 *
 *  - **NIP-57 zap receipt (9735)**: signed by one of the owner's [OwnerPaymentSettings.zapProviders],
 *    with its invoice amount matching the zap request ([ZapReceiptValidator]).
 *  - **NIP-B1 BOLT12 zap (9736)**: a payer proof bound to one of the owner's offers, crypto
 *    verified ([Bolt12ZapValidator]). Counted once per payment hash.
 *  - **NIP-61 nutzap (9321)**: from one of the owner's mints, every proof locked to the owner's
 *    P2PK key and carrying a NUT-12 DLEQ that checks against that mint's keys. That proves the
 *    mint signed them, not that they are unspent. Counted once per proof secret.
 *  - **NIP-BC on-chain zap (8333)**: [PaymentVerdict.Pending]; the chain lookup is the caller's.
 *    Counted once per transaction.
 *
 * The counted-once sets are in memory, bounded by [maxRemembered]; after a restart the caller
 * replays what it stored through [remember].
 */
class OwnerPayments(
    private val owner: HexKey,
    private val maxRemembered: Int = 100_000,
) {
    @Volatile
    var settings: OwnerPaymentSettings = OwnerPaymentSettings()

    private val bolt12 = Bolt12ZapValidator()
    private val lock = PlatformLock()
    private val seen = LinkedHashSet<String>()

    fun check(event: Event): PaymentVerdict =
        when (event) {
            is ZapReceiptEvent -> checkZapReceipt(event)
            is Bolt12ZapEvent -> checkBolt12(event)
            is NutzapEvent -> checkNutzap(event)
            is OnchainZapEvent -> checkOnchain(event)
            else -> PaymentVerdict.NotAPayment
        }

    /** Counts a stored payment (on restart, or once a [PaymentVerdict.Pending] one is verified). */
    fun remember(event: Event) {
        val ids = paymentIds(event) ?: return
        lock.withLock { ids.forEach { addLocked(it) } }
    }

    private fun checkZapReceipt(event: ZapReceiptEvent): PaymentVerdict {
        if (event.zappedAuthor().none { it == owner }) return PaymentVerdict.NotAPayment
        if (event.pubKey !in settings.zapProviders) return PaymentVerdict.Unproven
        val valid = ZapReceiptValidator.validate(event, event.pubKey, null) is ZapReceiptValidator.Result.Valid
        return if (valid) PaymentVerdict.Paid else PaymentVerdict.Unproven
    }

    private fun checkBolt12(event: Bolt12ZapEvent): PaymentVerdict {
        if (event.recipient() != owner) return PaymentVerdict.NotAPayment
        val offer = event.offer() ?: return PaymentVerdict.Unproven
        if (offer !in settings.bolt12Offers) return PaymentVerdict.Unproven
        val result = bolt12.validate(event, verifyEventSignature = false)
        if (result !is Bolt12ZapValidation.Valid || !result.proofCryptoVerified || result.recipient != owner) return PaymentVerdict.Unproven
        return claim(listOf(BOLT12 + result.paymentHashHex))
    }

    private fun checkNutzap(event: NutzapEvent): PaymentVerdict {
        if (event.recipient() != owner) return PaymentVerdict.NotAPayment
        val current = settings
        val key = current.nutzapKey?.let(::xOnly) ?: return PaymentVerdict.Unproven
        val mint = event.mintUrl()?.let(::normalizeMint) ?: return PaymentVerdict.Unproven
        val keysets =
            current.nutzapMints.entries
                .firstOrNull { normalizeMint(it.key) == mint }
                ?.value ?: return PaymentVerdict.Unproven
        val proofs = event.proofs().map { parseProof(it) ?: return PaymentVerdict.Unproven }
        if (proofs.isEmpty()) return PaymentVerdict.Unproven
        for (proof in proofs) {
            if (proof.amount <= 0) return PaymentVerdict.Unproven
            val lock = P2PK.parseSecret(proof.secret) ?: return PaymentVerdict.Unproven
            if (xOnly(lock.pubKeyHex) != key) return PaymentVerdict.Unproven
            val dleq = proof.dleq ?: return PaymentVerdict.Unproven
            val r = dleq.r ?: return PaymentVerdict.Unproven
            val keys = keysetFor(proof.id, keysets) ?: return PaymentVerdict.Unproven
            val mintPubKey = keys[proof.amount.toString()] ?: return PaymentVerdict.Unproven
            val ok =
                runCatching {
                    Bdhke.verifyDleqCarol(
                        secret = proof.secret.encodeToByteArray(),
                        r = r.hexToByteArray(),
                        e = dleq.e.hexToByteArray(),
                        s = dleq.s.hexToByteArray(),
                        unblindedC = proof.c.hexToByteArray(),
                        mintPubKey = mintPubKey.hexToByteArray(),
                    )
                }.getOrDefault(false)
            if (!ok) return PaymentVerdict.Unproven
        }
        return claim(proofs.map { NUTZAP + it.secret })
    }

    private fun checkOnchain(event: OnchainZapEvent): PaymentVerdict {
        if (event.recipient() != owner) return PaymentVerdict.NotAPayment
        val txid = event.txid() ?: return PaymentVerdict.Unproven
        return claim(listOf(ONCHAIN + txid.lowercase()), pending = true)
    }

    /** Records [ids] unless one is already counted. */
    private fun claim(
        ids: List<String>,
        pending: Boolean = false,
    ): PaymentVerdict =
        lock.withLock {
            if (ids.any { it in seen }) return PaymentVerdict.Duplicate
            ids.forEach { addLocked(it) }
            if (pending) PaymentVerdict.Pending else PaymentVerdict.Paid
        }

    private fun addLocked(id: String) {
        seen.add(id)
        while (seen.size > maxRemembered) {
            val eldest = seen.iterator()
            val _ = eldest.next()
            eldest.remove()
        }
    }

    private fun paymentIds(event: Event): List<String>? =
        when (event) {
            is Bolt12ZapEvent -> (bolt12.validate(event, verifyEventSignature = false) as? Bolt12ZapValidation.Valid)?.let { listOf(BOLT12 + it.paymentHashHex) }
            is NutzapEvent -> event.proofs().mapNotNull { parseProof(it)?.secret }.map { NUTZAP + it }
            is OnchainZapEvent -> event.txid()?.let { listOf(ONCHAIN + it.lowercase()) }
            else -> null
        }

    private fun keysetFor(
        id: String,
        keysets: Map<String, Map<String, String>>,
    ): Map<String, String>? {
        keysets[id]?.let { return it }
        // NUT-02 short ids: the one keyset that extends it, never a guess between several.
        val matches = keysets.entries.filter { it.key.startsWith(id) }
        return matches.singleOrNull()?.value
    }

    @Serializable
    private class ProofJson(
        val id: String,
        val amount: Long,
        val secret: String,
        @SerialName("C") val c: String,
        val dleq: DleqProofDto? = null,
    )

    private fun parseProof(json: String): ProofJson? = runCatching { JSON.decodeFromString<ProofJson>(json) }.getOrNull()

    companion object {
        private const val BOLT12 = "b12:"
        private const val NUTZAP = "nut:"
        private const val ONCHAIN = "btc:"

        private val JSON = Json { ignoreUnknownKeys = true }

        /** NIP-61 keys are written with or without the `02` prefix: compare the x coordinate. */
        private fun xOnly(key: String) = (if (key.length == 66) key.substring(2) else key).lowercase()

        private fun normalizeMint(url: String) = url.trim().trimEnd('/').lowercase()
    }
}
