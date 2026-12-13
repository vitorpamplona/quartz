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
package com.vitorpamplona.quartz.nip60Cashu.mintApi

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip60Cashu.bdhke.Bdhke
import com.vitorpamplona.quartz.nip60Cashu.p2pk.P2PK
import com.vitorpamplona.quartz.nip60Cashu.p2pk.signP2pkWitnesses
import com.vitorpamplona.quartz.nip60Cashu.seed.CashuDeterministic
import com.vitorpamplona.quartz.nip60Cashu.token.CashuProof
import com.vitorpamplona.quartz.nip60Cashu.token.TokenContent
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import com.vitorpamplona.quartz.utils.Log
import com.vitorpamplona.quartz.utils.runCatchingCancellable
import kotlin.coroutines.cancellation.CancellationException

/**
 * High-level mint operations: mint-from-LN, swap, melt-to-LN, send-as-token,
 * redeem-token.
 *
 * Composes [MintHttpClient] + [Bdhke] + amount splitting. Pure logic — no
 * Nostr publishing, no UI. The amethyst-layer `CashuWalletOps` wraps this with
 * Account.sendLiterallyEverywhere(...) and the kind:7375/7376/7374 event
 * lifecycle the spec requires.
 */
class CashuMintOperations(
    private val client: MintHttpClient,
    /**
     * NUT-13 strategy for secret + blinding-factor generation. Defaults to
     * pure-random; the wallet supplies a [DeterministicSecretFactory] when
     * it has a seed available so future kind:7375 losses can be recovered
     * via NUT-09 /v1/restore.
     */
    private val secretFactory: SecretFactory = RandomSecretFactory,
) {
    /**
     * Step 1 of mint-from-LN: ask the mint for a bolt11 invoice for `amount`
     * sats. Returns the quote, which contains the invoice the user must pay.
     *
     * The wallet should publish a kind:7374 quote event before returning to the
     * UI so that an interrupted flow can be recovered on next login.
     */
    suspend fun requestMintQuote(
        amountSats: Long,
        /**
         * NUT-20: optional 33-byte compressed pubkey hex that binds this
         * quote to a wallet keypair. Mints that support NUT-20 will refuse
         * to honour [mintProofs] without a matching signature. Mints that
         * don't ignore the field (extra-JSON tolerance), so always-on is
         * safe — no feature detection needed at quote time.
         */
        signingPubkey: String? = null,
    ): MintQuoteBolt11ResponseDto =
        client.mintQuoteBolt11(
            MintQuoteBolt11RequestDto(unit = "sat", amount = amountSats, pubkey = signingPubkey),
        )

    suspend fun mintQuoteStatus(quote: String): MintQuoteBolt11ResponseDto = client.mintQuoteBolt11Status(quote)

    /**
     * Step 2 of mint-from-LN: after the user pays the invoice, exchange the
     * paid quote for [amountSats] worth of proofs.
     *
     * Generates [amountSats] split into power-of-2 denominations, blinds each
     * output, posts to /v1/mint/bolt11, unblinds the responses, and returns
     * fresh proofs. The caller is responsible for publishing the proofs as
     * one kind:7375 event.
     */
    suspend fun mintProofs(
        quote: String,
        amountSats: Long,
        /**
         * NUT-20: when [requestMintQuote] was called with `signingPubkey`,
         * the matching mint request MUST carry a BIP-340 Schnorr signature
         * from the same key over `sha256(quote || B_0 || B_1 || …)`.
         * Pass the 32-byte private key (hex) here and the operation
         * computes + attaches the signature; pass null to skip NUT-20 and
         * fall back to NUT-04 behaviour.
         */
        signingPrivkey: String? = null,
    ): MintedProofs {
        val keyset = fetchKeyset()
        val outputs = createBlindedOutputs(amountSats, keyset)

        val outputDtos = outputs.map { it.toDto() }
        val signature =
            signingPrivkey?.let {
                MintQuoteSignature.sign(
                    quoteId = quote,
                    blindedMessageHexes = outputDtos.map { dto -> dto.bTick },
                    signingPrivkey = it.hexToByteArray(),
                )
            }

        val signatures =
            signedOrRecovered(outputs, executed = { mintQuoteStatus(quote).state == "ISSUED" }) {
                client
                    .mintBolt11(
                        MintBolt11RequestDto(
                            quote = quote,
                            outputs = outputDtos,
                            signature = signature,
                        ),
                    ).signatures
            }
        val proofs = unblindAll(outputs, signatures, keyset)
        return MintedProofs(proofs, keyset.id)
    }

    /**
     * Swap a set of proofs for new proofs.
     *
     * If [targetSplit] is supplied (positive Long), [targetSplit] sats are
     * blinded as one bucket and the remainder as change. Useful when sending:
     * the first bucket becomes the token to ship, the rest stays in the
     * wallet. If [targetSplit] is null, all amounts are reshuffled by power-of-2.
     */
    suspend fun swap(
        proofs: List<CashuProof>,
        targetSplit: Long? = null,
    ): SwapResult {
        if (proofs.isEmpty()) throw IllegalArgumentException("Nothing to swap")
        val total = proofs.sumOf { it.amount }
        if (targetSplit != null) {
            if (targetSplit <= 0) throw IllegalArgumentException("Target split must be > 0")
            if (targetSplit > total) throw IllegalArgumentException("Target split exceeds available proofs")
        }

        // NUT-02: reserve per-input fees from the output total. Fees are
        // charged per the keyset of EACH input proof — which may be an
        // inactive, rotated-out keyset whose fee differs from the active
        // output keyset — so price them from /v1/keysets, not from
        // `keyset.inputFeePpk`. Without this, a wallet holding proofs on a
        // 0-fee keyset against a mint whose active keyset charges a fee
        // (e.g. mint.coinos.io) reserves a fee the mint doesn't take and
        // the mint rejects the swap as "inputs/outputs not balanced".
        // The same list resolves any NUT-00 short keyset id to the full id
        // the mint knows — see [priceInputs].
        val (inputs, feeAtoms) = priceInputs(proofs)
        val outputTotal = total - feeAtoms
        if (targetSplit != null && targetSplit > outputTotal) {
            throw IllegalArgumentException("Target split $targetSplit exceeds outputs after fee ($outputTotal)")
        }
        // Zero is as dead as negative: no outputs to blind, and a mint rejects a swap with an
        // empty `outputs` ("no outputs provided"). A 1-sat proof on a 100-ppk keyset is the
        // common case. Fail here, before the swap and before fetching the active keyset, so
        // callers can tell it apart from a transient mint error and stop retrying it.
        if (outputTotal <= 0L) throw SwapFeeExceedsInputsException(total, feeAtoms)

        val keyset = fetchKeyset()

        // Batch all output construction into ONE secret reservation —
        // see [secretOutputsFor]. The wallet's persisted counter
        // advances by `sendAmounts.size + keepAmounts.size` in one
        // synchronized critical section.
        val sendAmounts = if (targetSplit != null) splitAmounts(targetSplit) else emptyList()
        val keepAmount = if (targetSplit != null) outputTotal - targetSplit else outputTotal
        val keepAmounts = if (keepAmount > 0L) splitAmounts(keepAmount) else emptyList()
        val combined = secretOutputsFor(sendAmounts + keepAmounts, keyset)
        val sendOutputs = combined.subList(0, sendAmounts.size)
        val keepOutputs = combined.subList(sendAmounts.size, combined.size)

        val allOutputs = sendOutputs + keepOutputs

        val signatures = swapOrRecover(inputs, allOutputs)

        // The mint MUST return one signature per output, in the same order.
        // We cannot match by content alone (signatures only echo `amount` +
        // `id`, not the blinded message `B_`), so the protocol relies on
        // positional correspondence. nutshell + cdk + cashu-ts all preserve
        // this — kept here as an invariant, not a heuristic.
        if (signatures.size != allOutputs.size) {
            throw MintProtocolException(
                "Mint returned ${signatures.size} signatures for ${allOutputs.size} outputs",
            )
        }

        val unblinded = unblindAll(allOutputs, signatures, keyset)
        val sendProofs = unblinded.subList(0, sendOutputs.size)
        val keepProofs = unblinded.subList(sendOutputs.size, unblinded.size)
        return SwapResult(send = sendProofs, keep = keepProofs, keysetId = keyset.id)
    }

    /**
     * Swap NIP-61 nutzap proofs (locked with NUT-11 P2PK) into fresh unlocked
     * proofs by signing the unlock witness with our wallet's P2PK private key
     * and routing through /v1/swap.
     *
     * Returns the unlocked proofs (all in [SwapResult.keep] since there's no
     * target split — we're absorbing all of the incoming amount).
     */
    suspend fun redeemNutzap(
        lockedProofs: List<CashuProof>,
        walletPrivkeyHex: String,
    ): SwapResult {
        if (lockedProofs.isEmpty()) throw IllegalArgumentException("No proofs to redeem")
        val unlocked =
            lockedProofs.map { proof ->
                P2PK.parseSecret(proof.secret)
                    ?: throw IllegalArgumentException("Proof secret is not a NUT-11 P2PK secret")
                val witness = P2PK.signWitness(proof.secret, walletPrivkeyHex)
                proof.copy(witness = witness)
            }
        return swap(unlocked, targetSplit = null)
    }

    /**
     * Redeem the proofs of an out-of-band token (a pasted `cashuA`/`cashuB`
     * string) into fresh proofs in our wallet.
     *
     * Unlike [redeemNutzap] — which assumes every proof is P2PK-locked to our
     * single wallet key — a pasted token may be plain, P2PK-locked, or a mix,
     * and the lock may target any key. [signP2pkWitnesses] inspects each secret
     * and, for locked proofs, asks [signingKeyFor] for the matching private key
     * (by the lock's x-only pubkey). Plain proofs pass straight through.
     *
     * Throws [P2PKUnredeemableException] if a locked proof's key is unknown —
     * caught upstream to show "this ecash is locked to a key you don't control"
     * instead of leaking the mint's raw `witness is missing` 400.
     */
    suspend fun redeemToken(
        proofs: List<CashuProof>,
        signingKeyFor: (lockPubKeyXOnly: String) -> String?,
    ): SwapResult {
        if (proofs.isEmpty()) throw IllegalArgumentException("Nothing to redeem")
        return swap(signP2pkWitnesses(proofs, signingKeyFor), targetSplit = null)
    }

    /**
     * Swap our unlocked proofs so that [targetSplit] sats are returned as
     * NUT-11 P2PK-locked proofs (recipient-spendable only with their
     * private key), and the remainder stays unlocked in our wallet.
     *
     * The caller bundles `result.send` into a kind:9321 NutzapEvent and
     * keeps `result.keep` as the change in a new kind:7375.
     */
    suspend fun swapToLocked(
        proofs: List<CashuProof>,
        recipientP2pkPubkeyHex: String,
        targetSplit: Long,
    ): SwapResult {
        if (proofs.isEmpty()) throw IllegalArgumentException("Nothing to swap")
        if (targetSplit <= 0) throw IllegalArgumentException("Target split must be > 0")
        val total = proofs.sumOf { it.amount }
        if (targetSplit > total) throw IllegalArgumentException("Target split exceeds available proofs")

        val keyset = fetchKeyset()
        // NUT-02: reserve per-input fees (priced per each input proof's own
        // keyset — see [swap]); change shrinks by the fee, send amount stays
        // whole (the recipient gets exactly targetSplit sats).
        val (inputs, feeAtoms) = priceInputs(proofs)
        val keepAmount = total - targetSplit - feeAtoms
        if (keepAmount < 0L) {
            throw IllegalArgumentException("Inputs $total don't cover send $targetSplit + fee $feeAtoms")
        }
        // Recipient-locked outputs use random `r` (the recipient owns the
        // proof, so NUT-13 recovery doesn't apply to those bytes), but
        // our change outputs go through the deterministic factory in one
        // batch — see [secretOutputsFor].
        val sendOutputs = splitAmounts(targetSplit).map { lockedOutputFor(it, keyset, recipientP2pkPubkeyHex) }
        val keepOutputs =
            if (keepAmount > 0L) secretOutputsFor(splitAmounts(keepAmount), keyset) else emptyList()
        val allOutputs = sendOutputs + keepOutputs

        // The recipient-locked outputs carry random secrets and blinding factors that exist
        // only here, so a lost answer is recovered now or never: see [signedOrRecovered].
        val signatures = swapOrRecover(inputs, allOutputs)

        if (signatures.size != allOutputs.size) {
            throw MintProtocolException(
                "Mint returned ${signatures.size} signatures for ${allOutputs.size} outputs",
            )
        }

        val unblinded = unblindAll(allOutputs, signatures, keyset)
        val sendProofs = unblinded.subList(0, sendOutputs.size)
        val keepProofs = unblinded.subList(sendOutputs.size, unblinded.size)
        return SwapResult(send = sendProofs, keep = keepProofs, keysetId = keyset.id)
    }

    /**
     * Ask the mint for a bolt11 melt quote: how much in fees this invoice will
     * cost on top of its amount. Caller selects the proofs that cover
     * `amount + fee_reserve` and passes them to [meltProofs].
     */
    suspend fun requestMeltQuote(invoice: String): MeltQuoteBolt11ResponseDto =
        client.meltQuoteBolt11(
            MeltQuoteBolt11RequestDto(unit = "sat", request = invoice),
        )

    suspend fun meltQuoteStatus(quote: String): MeltQuoteBolt11ResponseDto = client.meltQuoteBolt11Status(quote)

    /**
     * NUT-02 input fee the active (output) keyset would charge to spend a
     * proof set worth [amount] sats once it's split into power-of-two
     * denominations.
     *
     * [CashuWalletOps.meltToLightning] swaps its inputs down onto the
     * active keyset and the mint then charges this fee on top of
     * `amount + fee_reserve`. Sizing selection + the swap-down with this
     * fee included keeps the subsequent [meltProofs] from coming up short
     * ("Inputs total X < required Y").
     *
     * The fee comes from `/v1/keys` when the mint puts it there, else from
     * `/v1/keysets`: NUT-01 makes `input_fee_ppk` optional in the keys
     * response, and Nutshell before 0.19 leaves it out, while [meltProofs]
     * prices its inputs from `/v1/keysets`. Read from the keys alone, the
     * estimate was 0 at such a mint and every swapped-down melt fell short.
     */
    suspend fun activeKeysetInputFeeFor(amount: Long): Long {
        if (amount <= 0L) return 0L
        val keyset = fetchKeyset()
        val ppk = keyset.inputFeePpk ?: fetchKeysetList().firstOrNull { it.id == keyset.id }?.inputFeePpk
        return computeInputFee(splitAmounts(amount).size, ppk)
    }

    /**
     * NUT-02 input fee the mint would charge to spend [proofs], priced per
     * each proof's own keyset (active or inactive). Lets a caller size an LN
     * invoice / target amount so the subsequent [meltProofs] or [swap] isn't
     * left short by the fee.
     */
    suspend fun inputFeeFor(proofs: List<CashuProof>): Long = priceInputs(proofs).fee

    /**
     * Pay the bolt11 invoice. Spends [inputs], which must total at least
     * `quote.amount + quote.fee_reserve` plus the NUT-02 input fee. The fees the mint doesn't
     * spend come back as fresh proofs — see [unblindMeltChange].
     */
    suspend fun meltProofs(
        quote: MeltQuoteBolt11ResponseDto,
        inputs: List<CashuProof>,
        /**
         * NUT-08: whether to send the blank outputs the mint imprints its
         * refund of the unspent fees into, returned here as fresh proofs.
         * The NIP-60 wallet keeps this on (default) and rolls the change
         * into a new kind:7375. A one-shot redemption with nowhere to store
         * proofs (e.g. melting a received token straight to a Lightning
         * address) sets it false and lets the mint keep the unused reserve.
         */
        requestChange: Boolean = true,
    ): MeltResult {
        val total = inputs.sumOf { it.amount }
        val keyset = fetchKeyset()
        val (meltInputs, inputFee) = priceInputs(inputs)
        // NUT-02 input fee — separate from quote.feeReserve, which is the
        // upper bound on LN routing fees. The mint subtracts both from
        // inputs before paying the invoice; we must reserve both. Fees are
        // priced per each input proof's own keyset (which may be an
        // inactive, rotated-out keyset — see [swap]), so read them from
        // /v1/keysets rather than the active output keyset.
        val required = quote.amount + quote.feeReserve + inputFee
        if (total < required) throw IllegalArgumentException("Inputs total $total < required $required")

        // NUT-08: blank outputs for the fees the mint doesn't spend. It splits the refund into
        // power-of-two denominations, imprints one into each LEADING output and keeps what
        // doesn't fit, so the count matters. At most `total - quote.amount - inputFee` comes
        // back — the fee reserve plus anything the inputs hold beyond it — and sizing for that
        // maximum covers NUT-08's own `max(ceil(log2(fee_reserve)), 1)`, which the check above
        // guarantees to be no larger. The outputs are blank (`amount: 0`): the mint sets the
        // value, so the denominations are never ours to choose.
        val changeAmount = total - quote.amount - inputFee
        val changeOutputs =
            if (requestChange && changeAmount > 0) {
                secretOutputsFor(List(blankOutputsFor(changeAmount)) { 0L }, keyset)
            } else {
                emptyList()
            }

        val response =
            client.meltBolt11(
                MeltBolt11RequestDto(
                    quote = quote.quote,
                    inputs = meltInputs.map { it.toDto() },
                    outputs = changeOutputs.map { it.toDto() }.ifEmpty { null },
                ),
            )

        val paid = response.paid == true || response.state == "PAID"
        if (!paid) {
            throw MintProtocolException("Melt not completed (state=${response.state})")
        }

        // The invoice is paid from here on: nothing below may throw its way out, or the caller
        // would report an unpaid invoice for proofs the mint has already spent.
        val changeProofs =
            response.change?.let { sigs -> unblindMeltChange(changeOutputs, sigs, keyset) } ?: emptyList()

        return MeltResult(
            preimage = response.payment_preimage,
            changeProofs = changeProofs,
            keysetId = keyset.id,
        )
    }

    /**
     * Unblind the mint's NUT-08 refund of the fees it didn't spend.
     *
     * The mint splits the refund into power-of-two denominations of its own choosing, imprints
     * them into the LEADING blank outputs we sent, and returns those signatures in output order,
     * omitting the rest. So a signature belongs to the output at its position — never to the
     * first output whose amount it echoes, which is what an earlier version did: with outputs
     * then valued `[1, 8, 16]` and a 17-sat refund imprinted as `[16, 1]`, it paired the 16-sat
     * signature with the 16-sat output and unblinded it with the wrong r — silently, into a
     * proof the mint rejects at spend time.
     *
     * A NUT-12 DLEQ proof binds a signature to the exact blinded message, so it decides first
     * whenever the mint emits one; that is also what keeps a mint answering out of order from
     * mis-pairing. Each signature is unblinded with the keyset it names, as NUT-08 requires;
     * NUT-02 binds the mint to the outputs' keyset, so that is a second request only when the
     * mint substituted another.
     *
     * The melt has already paid, so a signature that can't be paired or unblinded is dropped
     * with a log line rather than thrown: the throw this replaces reported an unpaid invoice
     * for proofs the mint had spent, and discarded a refund that was still recoverable.
     */
    private suspend fun unblindMeltChange(
        outputs: List<BlindOutput>,
        signatures: List<BlindSignatureDto>,
        keyset: KeysetDto,
    ): List<CashuProof> {
        val keysetsById = HashMap<String, KeysetDto>().apply { put(keyset.id, keyset) }
        val taken = BooleanArray(outputs.size)
        val out = ArrayList<CashuProof>(signatures.size)
        signatures.forEachIndexed { position, sig ->
            try {
                // The outputs' keyset is the spec case; another one is one /v1/keys/{id} round trip.
                val sigKeyset = keysetsById[sig.id] ?: fetchKeysetById(sig.id).also { keysetsById[sig.id] = it }
                val index = changeOutputIndex(outputs, taken, position, sig, sigKeyset)
                if (index < 0) {
                    Log.w(TAG) { "Melt change: no output left for signature $position of ${signatures.size} (amount ${sig.amount}), dropping it" }
                    return@forEachIndexed
                }
                taken[index] = true
                out += unblindChangeOne(outputs[index], sig, sigKeyset)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Melt change: dropping signature $position of ${signatures.size} (amount ${sig.amount}, keyset ${sig.id})", e)
            }
        }
        return out
    }

    /**
     * The output a melt-change [sig] at [position] pairs with, or -1 when none is left. Its
     * DLEQ proof names the blinded message when the mint emits one; otherwise NUT-08's order
     * applies, and the output at [position] may already be taken by a signature that DLEQ
     * paired elsewhere.
     */
    private fun changeOutputIndex(
        outputs: List<BlindOutput>,
        taken: BooleanArray,
        position: Int,
        sig: BlindSignatureDto,
        keyset: KeysetDto,
    ): Int {
        val dleq = sig.dleq
        if (dleq != null) {
            val mintPubKey = keyset.keys[sig.amount.toString()]?.hexToByteArray()
            if (mintPubKey != null) {
                val cTick = sig.cTick.hexToByteArray()
                outputs.indices
                    .firstOrNull { index ->
                        !taken[index] &&
                            Bdhke.verifyDleq(
                                e = dleq.e.hexToByteArray(),
                                s = dleq.s.hexToByteArray(),
                                blindedMessage = outputs[index].bTick,
                                blindSignature = cTick,
                                mintPubKey = mintPubKey,
                            )
                    }?.let { return it }
            }
        }
        return if (position < outputs.size && !taken[position]) position else -1
    }

    /**
     * Unblind one melt-change pair. Unlike [unblindOne] this takes the denomination from the
     * signature — the mint imprinted it into a blank output — and files the proof under the
     * keyset the signature names, so the key that unblinds it is always the right one.
     */
    private fun unblindChangeOne(
        output: BlindOutput,
        signature: BlindSignatureDto,
        keyset: KeysetDto,
    ): CashuProof {
        val amount = signature.amount
        val mintPubKeyHex =
            keyset.keys[amount.toString()]
                ?: throw IllegalStateException("Mint keyset has no key for amount $amount")
        val mintPubKey = mintPubKeyHex.hexToByteArray()
        val cTickBytes = signature.cTick.hexToByteArray()

        // NUT-12 DLEQ verification — same contract as [unblindOne]: a
        // present proof must verify before the proof is trusted.
        signature.dleq?.let { dleq ->
            val ok =
                Bdhke.verifyDleq(
                    e = dleq.e.hexToByteArray(),
                    s = dleq.s.hexToByteArray(),
                    blindedMessage = output.bTick,
                    blindSignature = cTickBytes,
                    mintPubKey = mintPubKey,
                )
            if (!ok) {
                throw MintProtocolException(
                    "NUT-12 DLEQ verification failed for amount $amount — mint signature does not match its published keyset key",
                )
            }
        }

        val c =
            Bdhke.unblind(
                blindSignature = cTickBytes,
                r = output.r,
                mintPubKey = mintPubKey,
            )
        val dleq =
            signature.dleq?.let { src ->
                DleqProofDto(e = src.e, s = src.s, r = output.r.toHexKey())
            }
        return CashuProof(
            id = signature.id,
            amount = amount,
            secret = output.secretHex,
            c = c.toHexKey(),
            dleq = dleq,
        )
    }

    /**
     * NUT-09 restore — recover previously-minted blind signatures from
     * the mint by replaying deterministic blind messages and asking which
     * the mint has signed. Bridges a wallet's NUT-13 seed back into a
     * full proof set when the on-disk kind:7375s have been lost.
     *
     * Driver loop:
     *  1. Re-derive blind messages for counters `[startCounter, startCounter+batchSize)`
     *     at every NUT-13 amount denomination the mint exposes.
     *  2. POST to /v1/restore. Mint returns the subset it has signed —
     *     paired arrays of original blinded messages and the matching
     *     blind signatures, omitting any counter it never signed.
     *  3. Unblind each returned signature. The DLEQ check on
     *     [unblindOne] still applies — recovered proofs are verified
     *     identically to freshly-minted ones.
     *  4. Repeat with the next counter window. Stop after [emptyBatchesToStop]
     *     consecutive batches return zero proofs — that's the gap-limit
     *     heuristic (analogous to BIP-32 wallet recovery), bounding the
     *     scan to "where the seed has actually been used + one safety
     *     buffer" instead of scanning to Long.MAX.
     *
     * Note: NUT-09 only guarantees the mint returns signatures for
     * blinded messages it has signed. It does NOT tell us whether the
     * resulting proofs are unspent. The caller MUST run /v1/checkstate
     * on the returned proofs to filter out spent ones before treating
     * them as wallet balance. [CashuWalletOps] does this.
     *
     * @param seed The wallet's NUT-13 seed (64 bytes).
     * @param keysetId Single keyset to restore against. Caller iterates
     *                 across multiple keysets if needed.
     * @param startCounter First counter to try (0 for fresh recovery).
     * @param batchSize Counters per /v1/restore round-trip. CDK defaults
     *                  to 100; larger means fewer round-trips but
     *                  larger request bodies. 100 is a reasonable
     *                  compromise.
     * @param emptyBatchesToStop Consecutive zero-hit batches before we
     *                           call it done. CDK's default is 3 —
     *                           enough buffer for accidental gaps from
     *                           failed mints.
     * @param amounts Denominations to try at each counter. Defaults to
     *                the keyset's full amount list. The wallet may
     *                narrow this if it knows specific amounts were used.
     */
    suspend fun restore(
        seed: ByteArray,
        keysetId: String,
        startCounter: Long = 0L,
        batchSize: Int = 100,
        emptyBatchesToStop: Int = 3,
        amounts: List<Long>? = null,
    ): RestoreResult {
        val keyset = fetchKeysetById(keysetId)
        val denominations = (amounts ?: keyset.keys.keys.mapNotNull { it.toLongOrNull() }).sorted()
        if (denominations.isEmpty()) {
            throw IllegalStateException("Keyset $keysetId exposes no amount denominations")
        }

        // Cap each /v1/restore request at MAX_RESTORE_REQUEST_ITEMS outputs.
        // A keyset with the full power-of-2 denomination set (up to ~63 amounts)
        // multiplied by the default batchSize=100 produces 6300 outputs per
        // round-trip — far above the 1000-item validation cap that nutshell /
        // CDK enforce, which surfaces as "List should have at most 1000 items".
        // Honour the caller's batchSize when it already fits.
        val effectiveBatchSize =
            if (batchSize * denominations.size > MAX_RESTORE_REQUEST_ITEMS) {
                (MAX_RESTORE_REQUEST_ITEMS / denominations.size).coerceAtLeast(1)
            } else {
                batchSize
            }

        val recovered = mutableListOf<RecoveredProof>()
        var counter = startCounter
        var emptyStreak = 0
        var highestSeenCounter = startCounter - 1

        val perBatchSize = effectiveBatchSize * denominations.size
        while (emptyStreak < emptyBatchesToStop) {
            // Pre-sized collections — without these, the ArrayList /
            // HashMap resize ~10 times per 1000-output batch.
            // One materials slot per counter (bTick is 1-to-1 with the
            // deterministic (secret, r) pair derived from the counter),
            // not per (counter, amount) — the wallet only ever minted
            // one denomination per counter under NUT-13.
            val matsByBTick = HashMap<String, CounterMaterials>(effectiveBatchSize)
            val outputDtos = ArrayList<BlindedMessageDto>(perBatchSize)

            for (offset in 0 until effectiveBatchSize) {
                val c = counter + offset
                // Per-counter derivation: same (secret, r) pair the
                // wallet would have minted at this counter slot. We
                // try each amount denomination — the mint will only
                // return the signature(s) it actually issued at this
                // slot, if any.
                val secretBytes = CashuDeterministic.secretBytes(seed, keysetId, c)
                val r = CashuDeterministic.blindingFactor(seed, keysetId, c)
                val secretHex = secretBytes.toHexKey()
                val bTick = Bdhke.blind(secretHex.encodeToByteArray(), r)
                val bTickHex = bTick.toHexKey()
                matsByBTick[bTickHex] = CounterMaterials(c, secretHex, r, bTick)
                for (amount in denominations) {
                    outputDtos += BlindedMessageDto(amount = amount, id = keysetId, bTick = bTickHex)
                }
            }

            val response = client.restore(RestoreRequestDto(outputs = outputDtos))
            if (response.signatures.isEmpty()) {
                emptyStreak++
            } else {
                emptyStreak = 0
                // NUT-09 §2 echoes one signature per output we sent — but a
                // mint that matches its internal table by bTick alone (the
                // signed denomination is the source of truth, not the
                // echoed amount we asked about) returns the SAME signature
                // 63× per counter (once per denomination we probed).
                //
                // Dedupe to one (counter → signature) pair BEFORE the
                // unblind loop so a typical restore batch shrinks from
                // ~378 iterations to ~6 real unblinds.
                val uniqueByCounter = LinkedHashMap<Long, Pair<CounterMaterials, BlindSignatureDto>>()
                for (i in response.signatures.indices) {
                    val echo = response.outputs.getOrNull(i) ?: continue
                    val mat = matsByBTick[echo.bTick] ?: continue
                    if (mat.counter in uniqueByCounter) continue
                    uniqueByCounter[mat.counter] = mat to response.signatures[i]
                }
                for ((c, pair) in uniqueByCounter) {
                    val (mat, sig) = pair
                    val output = BlindOutput(sig.amount, keysetId, mat.r, mat.secretHex, mat.bTick)
                    val proof = unblindOne(output, sig, keyset)
                    recovered += RecoveredProof(proof, c)
                    if (c > highestSeenCounter) highestSeenCounter = c
                }
            }

            counter += effectiveBatchSize
        }

        return RestoreResult(
            keysetId = keysetId,
            proofs = recovered,
            // Caller should bump its persisted counter past this so a
            // subsequent mint doesn't reuse a slot we just confirmed
            // (with `+ 1` because the highest seen IS used).
            nextCounterAfterScan = if (recovered.isEmpty()) startCounter else highestSeenCounter + 1L,
        )
    }

    /**
     * Resolve one keyset's amount→pubkey map by id, **including keysets the
     * mint has rotated out of active service**.
     *
     * `/v1/keys` returns only the active keysets, so resolving through it
     * makes every inactive keyset unresolvable — and since a NUT-13 counter
     * chain is scoped to a keyset id, that silently made a NUT-09 restore of
     * anything minted before the mint's last rotation impossible: the restore
     * threw "Mint doesn't expose keyset X", or was never attempted at all.
     * NUT-01's `/v1/keys/{keyset_id}` is the endpoint that answers for any
     * keyset the mint has ever published, active or not, so ask that first and
     * keep the active-list lookup as the fallback for mints that don't serve
     * the per-id route.
     */
    private suspend fun fetchKeysetById(keysetId: String): KeysetDto {
        runCatchingCancellable { client.keysetById(keysetId) }
            .getOrNull()
            ?.keysets
            ?.firstOrNull { it.id == keysetId }
            ?.let { return it }

        val response = client.activeKeysets()
        return response.keysets.firstOrNull { it.id == keysetId }
            ?: throw IllegalStateException("Mint doesn't expose keyset $keysetId")
    }

    /** Public surface for callers that need the active keyset (NUT-09 restore driver). */
    suspend fun activeKeyset(): KeysetDto = fetchKeyset()

    /**
     * Every keyset id at this mint a NUT-09 restore should walk, for [unit],
     * active keysets first.
     *
     * A restore driver that only scans the *active* keyset finds nothing for a
     * wallet whose proofs were minted before the mint's last keyset rotation —
     * which, for a mint that rotates on any schedule at all, is most of an
     * older wallet's balance. Each keyset carries its own NUT-13 counter chain
     * (`m/129372'/0'/<keyset-id-int>'/<counter>'`), so proofs under a retired
     * keyset are simply not on the path the active-only scan derives.
     *
     * Active first so a caller that cares about counter bookkeeping (only the
     * active keyset can receive new mints, so only its counter governs future
     * derivations) sees it before spending its scan budget elsewhere.
     */
    suspend fun restorableKeysetIds(unit: String = "sat"): List<String> {
        val summaries = client.keysets().keysets.filter { it.unit == unit }
        if (summaries.isEmpty()) return listOfNotNull(runCatchingCancellable { activeKeyset().id }.getOrNull())
        return summaries.sortedByDescending { it.active }.map { it.id }.distinct()
    }

    /**
     * NUT-12 §3 Carol-side DLEQ verification on a batch of proofs that
     * arrived from OUTSIDE the wallet's own mint round-trips (an
     * incoming nutzap, an imported cashuB token, anything with a
     * `dleq.r` field). Without this, a malicious sender can hand us
     * junk proofs that look fine until spend time.
     *
     * For each proof:
     *  - if `proof.dleq` is null → skip silently. The sender's mint
     *    didn't emit NUT-12 or stripped it in transit. Treat as
     *    "no DLEQ data" rather than failure; spend-time validation
     *    still catches outright-invalid proofs.
     *  - if `proof.dleq.r` is null → skip. We can't reconstruct B'
     *    without the blinding factor. This is the case for the
     *    Alice-side proof (mint→wallet) where r is only known
     *    locally; should never happen on a proof we received from
     *    another wallet.
     *  - otherwise, look up the keyset's amount-pubkey and call
     *    [Bdhke.verifyDleqCarol]. Mismatch returns false and the
     *    caller should reject the whole token.
     *
     * Per-keyset: the function fetches whatever keyset id the first
     * proof references and assumes every other proof uses the same
     * one (or one of the mint's exposed keysets). Cross-keyset proofs
     * are allowed; each proof is verified against its own keyset's
     * amount key.
     */
    suspend fun verifyTokenDleq(proofs: List<CashuProof>): Boolean = dleqFailures(proofs).isEmpty()

    /**
     * The proofs of [proofs] that fail NUT-12 Carol verification, by the rules of
     * [verifyTokenDleq], with one `/v1/keys` round trip for the whole list (none when no proof
     * carries a DLEQ `r`). Lets a caller holding proofs from several senders drop only the bad
     * ones instead of re-verifying each sender's proofs with a fetch apiece.
     */
    suspend fun dleqFailures(proofs: List<CashuProof>): List<CashuProof> {
        // Nothing to check without a DLEQ tuple carrying `r`: skip the /v1/keys round trip.
        if (proofs.none { it.dleq?.r != null }) return emptyList()
        // Fetch all keysets the mint exposes so cross-keyset tokens
        // verify against the right amount key. Cheap — one round-trip.
        val allKeysets = client.activeKeysets().keysets.associateBy { it.id }
        // NUT-00: resolve a short keyset id first — looked up as it came, it
        // would miss and the proof would skip verification unnoticed.
        return proofs.filter { proof ->
            val dleq = proof.dleq ?: return@filter false
            val r = dleq.r ?: return@filter false
            val keyset =
                allKeysets[fullKeysetId(proof.id, allKeysets.keys)]
                    // Mint that issued the proof may have rotated keysets
                    // since — without the original keyset's keys we can't
                    // verify offline. Fall through to spend-time check.
                    ?: return@filter false
            val mintPubKeyHex = keyset.keys[proof.amount.toString()] ?: return@filter true
            !Bdhke.verifyDleqCarol(
                secret = proof.secret.encodeToByteArray(),
                r = r.hexToByteArray(),
                e = dleq.e.hexToByteArray(),
                s = dleq.s.hexToByteArray(),
                unblindedC = proof.c.hexToByteArray(),
                mintPubKey = mintPubKeyHex.hexToByteArray(),
            )
        }
    }

    /**
     * NUT-07 batched proof-state query. Returns a map from each proof's
     * secret to its mint-side state ("UNSPENT", "SPENT", "PENDING").
     * Used by NUT-09 restore to filter spent proofs out of the recovered
     * set before publishing — the mint will sign blind messages whether
     * the underlying secret has been spent or not.
     *
     * Chunked at [MAX_CHECKSTATE_REQUEST_ITEMS] `Y`s per request. The wallet
     * sweep ([scrubStaleProofs]) checks every proof it holds at a mint in one
     * call, and that set is unbounded — it grows with the wallet's history, and
     * a client that pages its whole proof set back off the relays can reach
     * four figures in a single sweep. Mints run the same Pydantic list caps on
     * `/v1/checkstate` that they do on `/v1/restore`, so an unchunked call
     * fails the whole sweep with a validation error at exactly the moment the
     * wallet has the most to reconcile.
     *
     * A proof whose `Y` the mint doesn't echo back is simply absent from the
     * result, as before — callers treat "not UNSPENT" and "not present" alike.
     */
    suspend fun checkStates(proofs: List<CashuProof>): Map<String, ProofState> {
        if (proofs.isEmpty()) return emptyMap()
        // NUT-07 checks by `Y` (hash-to-curve of the secret). That's an EC
        // operation per proof, so derive it once and keep both directions from
        // the same pass — computing it separately for the request list and for
        // the response lookup doubled the curve work on every sweep.
        val secretByY = HashMap<String, String>(proofs.size)
        val ys = ArrayList<String>(proofs.size)
        proofs.forEach { proof ->
            val y = Bdhke.hashToCurveCompressed(proof.secret.encodeToByteArray()).toHexKey()
            // First one wins: two proofs can legitimately carry the same secret
            // (a duplicated kind:7375 the dedup pass hasn't retired yet), and
            // they map to the same state anyway.
            if (y !in secretByY) {
                secretByY[y] = proof.secret
                ys.add(y)
            }
        }

        val out = HashMap<String, ProofState>(secretByY.size)
        ys.chunked(MAX_CHECKSTATE_REQUEST_ITEMS).forEach { chunk ->
            val response = client.checkState(CheckStateRequestDto(ys = chunk))
            for (row in response.states) {
                val secret = secretByY[row.y] ?: continue
                out[secret] = ProofState.fromWire(row.state)
            }
        }
        return out
    }

    private suspend fun fetchKeyset(): KeysetDto {
        val response = client.activeKeysets()
        return response.keysets.firstOrNull { it.unit == "sat" }
            ?: response.keysets.firstOrNull()
            ?: throw IllegalStateException("Mint exposes no keysets")
    }

    /** A proof set under the keyset ids the mint's input endpoints take, and the NUT-02 fee it pays. */
    private data class PricedInputs(
        val proofs: List<CashuProof>,
        val fee: Long,
    )

    /**
     * [proofs] with every NUT-00 short keyset id resolved to its full id and priced for the
     * NUT-02 input fee, from a single `/v1/keysets` fetch. Fees are charged per the keyset of
     * EACH input proof — which may be an inactive, rotated-out keyset whose fee differs from the
     * active one — so they are read from `/v1/keysets`, which lists every keyset, not from
     * `/v1/keys`. Resolving first matters: a proof under a short id would otherwise be priced
     * as a keyset the list doesn't know, at no fee.
     *
     * @throws AmbiguousKeysetIdException when a short id prefixes several of the mint's keysets.
     */
    private suspend fun priceInputs(proofs: List<CashuProof>): PricedInputs {
        val keysets = fetchKeysetList()
        val resolved = resolveKeysetIds(proofs, keysets.map { it.id })
        return PricedInputs(resolved, computeInputFee(resolved, feePpkByKeyset(keysets)))
    }

    /** The mint's keyset list, exactly as `/v1/keysets` serves it. */
    private suspend fun fetchKeysetList(): List<KeysetSummaryDto> = client.keysets().keysets

    private fun feePpkByKeyset(keysets: List<KeysetSummaryDto>): Map<String, Long> = keysets.associate { it.id to (it.inputFeePpk ?: 0L) }

    /**
     * NUT-00: [proofs] under their full keyset ids.
     *
     * A v4 token may name a keyset by its short id, the first 8 bytes of the 33-byte id —
     * `01fc0ec0e59cd6fa` for `01fc0ec0e59cd6fa01b7…a821` — and the wallet MUST resolve it before
     * processing the proofs: the mint never sees the short form, and every endpoint takes the
     * full id. It is resolved by prefix against [keysetIds], the ids the mint publishes, which
     * every caller here already holds for fee pricing or key lookup. An id the list doesn't
     * extend — a keyset the mint no longer lists, or not a short id at all — is left as it came,
     * for the mint to refuse with its own error.
     *
     * @throws AmbiguousKeysetIdException when a short id prefixes more than one keyset. NUT-00
     * requires the wallet to fail rather than guess.
     */
    private fun resolveKeysetIds(
        proofs: List<CashuProof>,
        keysetIds: Collection<String>,
    ): List<CashuProof> {
        if (keysetIds.isEmpty()) return proofs
        return proofs.map { proof ->
            val fullId = fullKeysetId(proof.id, keysetIds)
            if (fullId == proof.id) proof else proof.copy(id = fullId)
        }
    }

    /**
     * The full keyset id [id] stands for among [keysetIds]: itself when they list it; when it is
     * a short id, the one keyset that extends it. A short id they don't extend stays as it came.
     *
     * @throws AmbiguousKeysetIdException when [id] is a short id prefixing several of them.
     */
    private fun fullKeysetId(
        id: String,
        keysetIds: Collection<String>,
    ): String {
        if (id in keysetIds || id.length != SHORT_KEYSET_ID_HEX_LENGTH) return id
        val matches = keysetIds.filter { it.startsWith(id) }
        return when (matches.size) {
            0 -> id
            1 -> matches.single()
            else -> throw AmbiguousKeysetIdException(id, matches)
        }
    }

    private suspend fun createBlindedOutputs(
        amount: Long,
        keyset: KeysetDto,
    ): List<BlindOutput> = secretOutputsFor(splitAmounts(amount), keyset)

    /**
     * Construct standard (non-P2PK) blind outputs for a list of amounts
     * with ONE batch call to the secret factory. Reserves all required
     * counters in a single atomic critical section — calling
     * [SecretFactory.nextSecret] per amount instead would take the
     * @Synchronized lock + dirty `AccountSettings.saveable` N times.
     */
    private suspend fun secretOutputsFor(
        amounts: List<Long>,
        keyset: KeysetDto,
    ): List<BlindOutput> {
        if (amounts.isEmpty()) return emptyList()
        // NUT-00: secret is a UTF-8 hex string of 32 secret bytes.
        // [secretFactory] decides whether those bytes are pure-random or
        // NUT-13-derived from a wallet seed; either way the on-wire shape
        // is identical so the mint can't tell which scheme we're using.
        // Two steps on purpose. reserve() suspends and persists the NUT-13
        // counter; derive() is pure. Keeping them apart means the durability
        // boundary is visible here, at the only layer that can await it, rather
        // than hidden inside secret derivation.
        val reservation = secretFactory.reserve(keyset.id, amounts.size)
        val derived = secretFactory.derive(reservation, amounts.size)
        return amounts.mapIndexed { i, amount ->
            val pair = derived[i]
            val bTick = Bdhke.blind(pair.secretHex.encodeToByteArray(), pair.blindingFactor)
            BlindOutput(amount, keyset.id, pair.blindingFactor, pair.secretHex, bTick)
        }
    }

    /**
     * Like [secretOutputFor] but the secret is a NUT-11 P2PK lock string so
     * the resulting proof can only be redeemed with [recipientPubKeyHex]'s
     * private key. Used by [swapToLocked] when minting nutzap outputs.
     */
    private fun lockedOutputFor(
        amount: Long,
        keyset: KeysetDto,
        recipientPubKeyHex: String,
    ): BlindOutput {
        val r = Bdhke.randomScalar()
        val secret = P2PK.lockedSecret(recipientPubKeyHex)
        val bTick = Bdhke.blind(secret.encodeToByteArray(), r)
        return BlindOutput(amount, keyset.id, r, secret, bTick)
    }

    private fun unblindAll(
        outputs: List<BlindOutput>,
        signatures: List<BlindSignatureDto>,
        keyset: KeysetDto,
    ): List<CashuProof> {
        if (signatures.size != outputs.size) {
            throw IllegalStateException(
                "Got ${signatures.size} signatures for ${outputs.size} outputs",
            )
        }
        val out = ArrayList<CashuProof>(outputs.size)
        for (i in outputs.indices) {
            out += unblindOne(outputs[i], signatures[i], keyset)
        }
        return out
    }

    private fun unblindOne(
        output: BlindOutput,
        signature: BlindSignatureDto,
        keyset: KeysetDto,
    ): CashuProof {
        if (signature.amount != output.amount) {
            throw IllegalStateException(
                "Signature amount ${signature.amount} != output amount ${output.amount}",
            )
        }
        val mintPubKeyHex =
            keyset.keys[output.amount.toString()]
                ?: throw IllegalStateException("Mint keyset has no key for amount ${output.amount}")
        val mintPubKey = mintPubKeyHex.hexToByteArray()
        val cTickBytes = signature.cTick.hexToByteArray()

        // NUT-12 DLEQ verification. When the mint emits a DLEQ proof
        // alongside the blind signature, we MUST verify it before we
        // treat the resulting proof as valid — without this check, a
        // malicious or buggy mint can hand us a junk C' that fails only
        // at spend time, by which point a sender already considers the
        // payment complete. Older mints omit the dleq field entirely;
        // we accept those silently for backwards compatibility.
        signature.dleq?.let { dleq ->
            val ok =
                Bdhke.verifyDleq(
                    e = dleq.e.hexToByteArray(),
                    s = dleq.s.hexToByteArray(),
                    blindedMessage = output.bTick,
                    blindSignature = cTickBytes,
                    mintPubKey = mintPubKey,
                )
            if (!ok) {
                throw MintProtocolException(
                    "NUT-12 DLEQ verification failed for amount ${output.amount} — mint signature does not match its published keyset key",
                )
            }
        }

        val c =
            Bdhke.unblind(
                blindSignature = cTickBytes,
                r = output.r,
                mintPubKey = mintPubKey,
            )
        // Retain (e, s, r) on the resulting proof per NUT-12 §3 so
        // anything that later forwards this proof to another wallet —
        // a cashuB token, a kind:9321 nutzap — gives the recipient the
        // full Carol-verification tuple. Without `r`, the recipient
        // can't reconstruct B' and falls back to "trust on first
        // spend"; with all three, they can verify against the mint's
        // keyset key offline. When the mint doesn't emit dleq the
        // field stays null and downstream consumers handle that the
        // same way they do today (no Carol check, fall back to spend-
        // time validation).
        val dleq =
            signature.dleq?.let { src ->
                DleqProofDto(
                    e = src.e,
                    s = src.s,
                    r = output.r.toHexKey(),
                )
            }
        return CashuProof(
            id = output.keysetId,
            amount = output.amount,
            secret = output.secretHex,
            c = c.toHexKey(),
            dleq = dleq,
        )
    }

    companion object {
        private const val TAG = "CashuMintOperations"

        /** NUT-00: a short keyset id is the first 8 bytes of the 33-byte id — 16 of its 66 hex characters. */
        private const val SHORT_KEYSET_ID_HEX_LENGTH: Int = 16

        /**
         * NUT-08: how many blank melt outputs carry a refund of up to [amount] back in full.
         *
         * The mint splits a refund into power-of-two denominations and imprints one into each
         * leading blank output, keeping what doesn't fit. `ceil(log2(amount))` outputs are enough
         * for every split of any refund up to [amount], and one is enough for a refund of 1. That
         * is the spec's `max(ceil(log2(fee_reserve)), 1)`, taken on the most the mint can return.
         *
         * `ceil(log2(amount))` is the bit length of `amount - 1`: no floating point, so it holds
         * for amounts past 2^53.
         */
        @InternalQuartzApi
        fun blankOutputsFor(amount: Long): Int {
            require(amount >= 0L) { "Amount must be non-negative" }
            if (amount <= 1L) return amount.toInt()
            return (amount - 1).toString(2).length
        }

        /**
         * Upper bound on outputs per `/v1/restore` request body. The cashu
         * spec doesn't pin a value; nutshell + CDK + minibits all enforce
         * a 1000-item Pydantic cap. 500 leaves headroom for response
         * doubling (mint echoes outputs alongside signatures) and any
         * future tightening.
         */
        const val MAX_RESTORE_REQUEST_ITEMS: Int = 500

        /**
         * Upper bound on `Y`s per `/v1/checkstate` request body. Same
         * reasoning as [MAX_RESTORE_REQUEST_ITEMS], but the response carries
         * one small state row per `Y` rather than a full blind signature, so
         * there is no doubling to leave headroom for.
         */
        const val MAX_CHECKSTATE_REQUEST_ITEMS: Int = 500

        /** Re-exported from [splitAmountIntoDenominations] for convenience. */
        fun splitAmounts(amount: Long): List<Long> = splitAmountIntoDenominations(amount)

        /**
         * NUT-02 input-fee math. Total fee in atoms for [numInputs] proofs
         * spent against a keyset with [inputFeePpk] parts-per-thousand:
         * `ceil(numInputs * inputFeePpk / 1000)`. Absent (null) ppk means
         * the mint is on an older NUT-02 release and charges no fee.
         *
         * Ceiling division avoids the underpay-by-one-sat case that mints
         * reject as "amount-mismatch". `(a + b - 1) / b` is the standard
         * positive-integer ceiling formula; no overflow concerns at the
         * scales any wallet hits (numInputs * 1000 fits in Long).
         */
        fun computeInputFee(
            numInputs: Int,
            inputFeePpk: Long?,
        ): Long {
            val ppk = inputFeePpk ?: 0L
            if (ppk <= 0L || numInputs <= 0) return 0L
            return (numInputs.toLong() * ppk + 999L) / 1000L
        }

        /**
         * NUT-02 input-fee math for a heterogeneous set of input proofs.
         *
         * Each proof is charged the `input_fee_ppk` of *its own* keyset —
         * NOT the wallet's currently-active keyset. A mint that rotated
         * keysets and changed its fee policy (mint.coinos.io: old keyset
         * 0 ppk, new keyset 100 ppk) charges per the keyset the proof was
         * minted under. The total fee is `ceil(sum(input_fee_ppk_i) / 1000)`,
         * with the ceiling applied once to the SUM (per spec), not per input.
         *
         * [feePpkByKeyset] maps keyset id → its `input_fee_ppk`; a proof
         * whose keyset is absent (mint dropped it entirely) contributes 0.
         */
        fun computeInputFee(
            proofs: List<CashuProof>,
            feePpkByKeyset: Map<String, Long>,
        ): Long {
            val sumPpk = proofs.sumOf { (feePpkByKeyset[it.id] ?: 0L).coerceAtLeast(0L) }
            if (sumPpk <= 0L) return 0L
            return (sumPpk + 999L) / 1000L
        }
    }

    /** `/v1/swap` of [inputs] for [outputs], its signatures recovered when the answer is lost. */
    private suspend fun swapOrRecover(
        inputs: List<CashuProof>,
        outputs: List<BlindOutput>,
    ): List<BlindSignatureDto> =
        signedOrRecovered(outputs, executed = { inputsSpent(inputs) }) {
            client
                .swap(
                    SwapRequestDto(
                        inputs = inputs.map { it.toDto() },
                        outputs = outputs.map { it.toDto() },
                    ),
                ).signatures
        }

    /**
     * The signatures [request] gets for [outputs], or, when it fails in a way that leaves
     * unknown whether the mint signed them ([mayHaveBeenExecuted]), the signatures the mint
     * holds for those very blinded messages (NUT-09 `/v1/restore`).
     *
     * A request's answer can be lost after the mint did the work: a dropped connection, a
     * timeout, a proxy's 5xx. The HTTP client may also send the request again, and a mint
     * without NUT-19 caching then answers the resend with "proofs already spent" or "outputs
     * already signed". Taken as a failure, the swap's outputs exist only at the mint: those
     * from the seed until a NUT-09 scan, and a nutzap's recipient-locked outputs, whose
     * secrets and blinding factors are random and live only in [outputs], never.
     *
     * Every output must come back signed, and [executed] must confirm that the request ran:
     * a swap's inputs are spent, a mint quote is issued. Another install of the same seed
     * derives the same blinded messages, so signatures alone could be its own outputs;
     * without that confirmation the original failure is rethrown.
     */
    private suspend fun signedOrRecovered(
        outputs: List<BlindOutput>,
        executed: suspend () -> Boolean,
        request: suspend () -> List<BlindSignatureDto>,
    ): List<BlindSignatureDto> {
        try {
            return request()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (outputs.isEmpty() || !e.mayHaveBeenExecuted()) throw e
            val recovered =
                runCatchingCancellable { signaturesHeldFor(outputs)?.takeIf { executed() } }
                    .onFailure { Log.w(TAG, "Could not check whether the mint signed the outputs of a failed request", it) }
                    .getOrNull()
                    ?: throw e
            Log.w(TAG, "The mint signed ${outputs.size} output(s) whose answer was lost; recovered them via NUT-09", e)
            return recovered
        }
    }

    /** The mint's signatures for every one of [outputs], in their order, or null unless it holds them all. */
    private suspend fun signaturesHeldFor(outputs: List<BlindOutput>): List<BlindSignatureDto>? {
        val dtos = outputs.map { it.toDto() }
        val response = client.restore(RestoreRequestDto(outputs = dtos))
        val byBlindedMessage = HashMap<String, BlindSignatureDto>(response.signatures.size)
        response.signatures.forEachIndexed { i, signature ->
            response.outputs.getOrNull(i)?.let { byBlindedMessage[it.bTick] = signature }
        }
        return dtos.map { byBlindedMessage[it.bTick] ?: return null }
    }

    private suspend fun inputsSpent(inputs: List<CashuProof>): Boolean {
        val states = checkStates(inputs)
        return inputs.all { states[it.secret] == ProofState.SPENT }
    }

    private data class BlindOutput(
        val amount: Long,
        val keysetId: String,
        val r: ByteArray,
        val secretHex: String,
        val bTick: ByteArray,
    ) {
        fun toDto() = BlindedMessageDto(amount = amount, id = keysetId, bTick = bTick.toHexKey())
    }

    private fun CashuProof.toDto() = ProofDto(amount = amount, id = id, secret = secret, c = c, witness = witness)
}

data class MintedProofs(
    val proofs: List<CashuProof>,
    val keysetId: String,
) {
    fun toTokenContent(mintUrl: String): TokenContent = TokenContent(mint = mintUrl, proofs = proofs)
}

/**
 * A [CashuMintOperations.swap] whose NUT-02 input fee takes the whole input value, so nothing is
 * left to blind. Deterministic for that proof set: retrying the same proofs fails the same way,
 * but swapping them together with more proofs can succeed, since the fee is rounded up once per
 * swap (ten 1-sat proofs at 100 ppk cost 1 sat together, but 1 sat each alone).
 *
 * An [IllegalArgumentException], like the other "these inputs can't work" refusals of [swap].
 */
class SwapFeeExceedsInputsException(
    val inputTotal: Long,
    val fee: Long,
) : IllegalArgumentException("Inputs $inputTotal don't cover NUT-02 fee $fee: nothing left to swap")

/**
 * A NUT-00 short keyset id that prefixes more than one of the mint's keysets ([candidates]), so
 * the proofs under it can't be attributed to a single one. NUT-00 has the wallet fail rather
 * than guess; the mint's keyset list decides, so retrying fails the same way until it changes.
 *
 * An [IllegalArgumentException], like the other "these inputs can't work" refusals of [CashuMintOperations.swap].
 */
class AmbiguousKeysetIdException(
    val keysetId: String,
    val candidates: List<String>,
) : IllegalArgumentException("Short keyset id $keysetId matches ${candidates.size} of the mint's keysets, so it can't be resolved")

data class SwapResult(
    val send: List<CashuProof>,
    val keep: List<CashuProof>,
    val keysetId: String,
)

data class MeltResult(
    val preimage: String?,
    val changeProofs: List<CashuProof>,
    val keysetId: String,
)

/** A single proof recovered via NUT-09 plus the counter that derived it. */
data class RecoveredProof(
    val proof: CashuProof,
    val counter: Long,
)

/**
 * Per-counter derivation materials reused across every denomination
 * we probe inside one /v1/restore batch. `bTick` is deterministic in
 * `(seed, keysetId, counter)` so it identifies the counter slot on
 * its own — the amount is whatever the mint actually signed.
 */
private data class CounterMaterials(
    val counter: Long,
    val secretHex: String,
    val r: ByteArray,
    val bTick: ByteArray,
)

/**
 * Outcome of [CashuMintOperations.restore]. [proofs] are unblinded
 * NUT-12-verified blind signatures the mint returned for this keyset;
 * the caller must still run /v1/checkstate to filter out spent ones.
 * [nextCounterAfterScan] is `max(scanned_counter) + 1` (or
 * `startCounter` when nothing was recovered) — the wallet should bump
 * its persisted counter to at least this value to avoid future reuse.
 */
data class RestoreResult(
    val keysetId: String,
    val proofs: List<RecoveredProof>,
    val nextCounterAfterScan: Long,
)

/**
 * Whether this failure of a signing request leaves unknown whether the mint did the work:
 * no readable answer (a dropped connection, a timeout, an unparseable body), a 5xx or a
 * proxy's 408/499, or a refusal a mint gives to a resend of a request it already ran (the
 * inputs spent or pending, the outputs signed or pending, the quote issued). A refusal of
 * the request itself (an invalid proof, an unbalanced transaction, a rate limit) is not.
 */
private fun Throwable.mayHaveBeenExecuted(): Boolean =
    when (this) {
        is MintHttpException -> {
            val text = detail?.lowercase().orEmpty()
            httpStatus >= 500 ||
                httpStatus == 408 ||
                httpStatus == 499 ||
                code in RESEND_REFUSAL_CODES ||
                "already spent" in text ||
                "already signed" in text ||
                "already been signed" in text ||
                "duplicate output" in text ||
                "already issued" in text
        }

        else -> {
            true
        }
    }

/**
 * NUT-00 codes a mint answers a resend of a request it already ran with: 11001 proofs spent,
 * 11002 proofs pending, 11003 outputs signed, 11004 outputs pending, 11008 duplicate outputs,
 * 20002 quote issued, and Nutshell before 0.19's 10002 for signed outputs.
 */
private val RESEND_REFUSAL_CODES = setOf(10002, 11001, 11002, 11003, 11004, 11008, 20002)
