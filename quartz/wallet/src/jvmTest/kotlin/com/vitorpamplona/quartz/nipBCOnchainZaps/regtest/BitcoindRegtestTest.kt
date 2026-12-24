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
package com.vitorpamplona.quartz.nipBCOnchainZaps.regtest

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.Base58
import com.vitorpamplona.quartz.nipBCOnchainZaps.address.BitcoinAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.builder.OnchainZapBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.chain.Utxo
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtFinalizer
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSignatureVerifier
import com.vitorpamplona.quartz.nipBCOnchainZaps.psbt.PsbtSigner
import com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRpc.Companion.arr
import com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRpc.Companion.btc
import com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRpc.Companion.obj
import com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRpc.Companion.sats
import com.vitorpamplona.quartz.nipBCOnchainZaps.regtest.BitcoindRpc.Companion.str
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPaymentAddress
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.SilentPaymentBuilder
import com.vitorpamplona.quartz.nipBCOnchainZaps.silentpayments.silentPaymentShare
import com.vitorpamplona.quartz.nipBCOnchainZaps.taproot.TaprootAddress
import com.vitorpamplona.quartz.utils.secp256k1.secp256k1Backend
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import java.security.SecureRandom
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The NIP-BC wallet's transactions against a real Bitcoin Core node on regtest: what quartz
 * builds and signs must be what Core relays and mines, at the fee quartz says, to outputs the
 * receiving wallet can spend. The unit tests check quartz against vectors; this checks it against
 * the consensus and relay rules of the node the network actually runs.
 *
 * Skipped unless a node is given: `tools/bitcoind-regtest/run.sh` starts one and runs this
 * class, or pass `-PbitcoindRpc=http://user:password@127.0.0.1:18443` for a node of your own.
 * Every run makes its own wallets and keys, so a node can be reused.
 */
class BitcoindRegtestTest {
    private val rpcUrl: String? = System.getProperty("bitcoindRpc") ?: System.getenv("BITCOIND_RPC")

    private val random = SecureRandom()
    private val run = ByteArray(4).also(random::nextBytes).toHexKey()

    private fun newKey(): ByteArray {
        while (true) {
            val key = ByteArray(32).also(random::nextBytes)
            if (secp256k1Backend.secKeyVerify(key)) return key
        }
    }

    private class Sender(
        val privKey: ByteArray,
    ) {
        val pubKey = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(privKey)).copyOfRange(1, 33).toHexKey()
        val script: ByteArray = TaprootAddress.scriptPubKeyForRecipient(pubKey)
        val outputKey: String = script.copyOfRange(2, 34).toHexKey()
    }

    /** A node, a funded miner wallet and the helpers each check needs; null when no node is set. */
    private inner class Node(
        val rpc: BitcoindRpc,
    ) {
        val miner = "quartz-$run-miner"
        val minerAddress: String
        val minerScript: ByteArray

        init {
            rpc.call("createwallet", miner)
            minerAddress = rpc.call("getnewaddress", wallet = miner).str
            minerScript = scriptOf(minerAddress)
            // Coinbase outputs mature after 100 blocks.
            rpc.call("generatetoaddress", 101, minerAddress)
        }

        fun mine(blocks: Int = 1) {
            rpc.call("generatetoaddress", blocks, minerAddress)
        }

        fun scriptOf(address: String): ByteArray =
            rpc
                .call("getaddressinfo", address, wallet = miner)
                .obj["scriptPubKey"]!!
                .str
                .hexToByteArray()

        fun withChecksum(descriptor: String): String = descriptor + "#" + rpc.call("getdescriptorinfo", descriptor).obj["checksum"]!!.str

        /** Regtest's WIF of a compressed key, for descriptors that hold a private key. */
        fun wif(privKey: ByteArray): String = Base58.encodeCheck(byteArrayOf(0xEF.toByte()) + privKey + byteArrayOf(0x01))

        /** Pays the sender's Taproot address [amounts] from the miner, one output each, and confirms them. */
        fun fund(
            sender: Sender,
            amounts: List<Long>,
        ): List<Utxo> {
            val address = rpc.call("deriveaddresses", withChecksum("rawtr(${sender.outputKey})")).arr[0].str
            val txids = amounts.map { rpc.callNamed("sendtoaddress", mapOf("address" to address, "amount" to btc(it), "fee_rate" to 2), wallet = miner).str }
            mine()
            return txids.zip(amounts).map { (txid, amount) ->
                val vout =
                    rpc
                        .call("getrawtransaction", txid, true)
                        .obj["vout"]!!
                        .arr
                        .first { it.obj["scriptPubKey"]!!.obj["hex"]!!.str == sender.script.toHexKey() && sats(it.obj["value"]!!) == amount }
                Utxo(txid, vout.obj["n"]!!.str.toInt(), amount, confirmations = 1)
            }
        }

        inner class Verdict(
            json: JsonElement,
        ) {
            val allowed = json.obj["allowed"]!!.str.toBoolean()
            val reason = json.obj["reject-reason"]?.str
            val vsize = json.obj["vsize"]?.str?.toLong()
            val feeSats =
                json.obj["fees"]
                    ?.obj
                    ?.get("base")
                    ?.let(::sats)
        }

        fun testAccept(rawHex: String): Verdict = Verdict(rpc.call("testmempoolaccept", listOf(rawHex)).arr[0])

        /** Broadcasts and mines [rawHex], and returns its txid. */
        fun broadcast(rawHex: String): String {
            val txid = rpc.call("sendrawtransaction", rawHex).str
            mine()
            val confirmations =
                rpc
                    .call("getrawtransaction", txid, true)
                    .obj["confirmations"]
                    ?.str
                    ?.toInt() ?: 0
            assertTrue(confirmations >= 1, "$txid was not mined")
            return txid
        }

        fun createWallet(name: String) = rpc.call("createwallet", name)

        fun importDescriptors(
            wallet: String,
            descriptors: List<String>,
        ) {
            val result = rpc.call("importdescriptors", descriptors.map { mapOf("desc" to withChecksum(it), "timestamp" to 0) }, wallet = wallet)
            result.arr.forEach { assertTrue(it.obj["success"]!!.str.toBoolean(), "importdescriptors: $it") }
        }

        /** Every confirmed output [wallet] can spend, as (address, sats). */
        fun unspent(wallet: String): List<Pair<String, Long>> = rpc.call("listunspent", 1, wallet = wallet).arr.map { it.obj["address"]!!.str to sats(it.obj["amount"]!!) }

        /** Has [wallet] sign and send everything it holds back to the miner: proof it controls it. */
        fun sweepToMiner(wallet: String) {
            val result = rpc.callNamed("sendall", mapOf("recipients" to listOf(minerAddress), "fee_rate" to 2), wallet = wallet).obj
            assertTrue(result["complete"]!!.str.toBoolean(), "$wallet could not sign its sweep: $result")
            mine()
            assertEquals(emptyList(), unspent(wallet), "$wallet still holds outputs after its sweep")
        }
    }

    private val node: Node? by lazy { rpcUrl?.let { Node(BitcoindRpc(it)) } }

    private fun withNode(check: Node.() -> Unit) {
        val n = node
        if (n == null) {
            println("BitcoindRegtestTest skipped: no node (tools/bitcoind-regtest/run.sh, or -PbitcoindRpc=http://user:pass@host:port)")
            return
        }
        n.check()
    }

    private fun sign(
        sender: Sender,
        built: OnchainZapBuilder.Result,
    ): String {
        assertEquals(built.selectedUtxos.size, PsbtSigner.signKeyPathInputs(built.psbt, sender.privKey))
        assertTrue(PsbtSignatureVerifier.verifyAllKeyPathInputs(built.psbt))
        return PsbtFinalizer.finalize(built.psbt).serialize().toHexKey()
    }

    /** Core relays it, charges the fee quartz computed, and that fee meets the rate asked for. */
    private fun Node.assertAccepted(
        rawHex: String,
        built: OnchainZapBuilder.Result,
        feeRate: Double,
        label: String,
    ) {
        val verdict = testAccept(rawHex)
        assertTrue(verdict.allowed, "$label: Core refused it: ${verdict.reason}")
        assertEquals(built.feeSats, verdict.feeSats, "$label: Core's fee")
        val vsize = verdict.vsize!!
        assertTrue(built.feeSats >= ceil(vsize * feeRate).toLong(), "$label: ${built.feeSats} sats for $vsize vB is under $feeRate sat/vB")
    }

    @Test
    fun paysEveryAddressTypeAndTheReceivingWalletSpendsIt() =
        withNode {
            val receiver = "quartz-$run-receiver"
            createWallet(receiver)
            // Legacy, nested SegWit, SegWit v0 and Taproot from the receiving wallet, and P2WSH
            // from a key imported into it (Core's wallet hands out no P2WSH addresses of its own).
            val addresses =
                listOf("legacy", "p2sh-segwit", "bech32", "bech32m").map { rpc.call("getnewaddress", "", it, wallet = receiver).str }.toMutableList()
            val wshKey = newKey()
            importDescriptors(receiver, listOf("wsh(pk(${wif(wshKey)}))"))
            val wshPub = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(wshKey)).toHexKey()
            addresses += rpc.call("deriveaddresses", withChecksum("wsh(pk($wshPub))")).arr[0].str

            val scripts = addresses.map { scriptOf(it) }
            // P2PKH, P2SH, P2WPKH, P2TR, P2WSH, each with its own dust limit in quartz.
            assertEquals(listOf(546L, 540L, 294L, 330L, 330L), scripts.map { BitcoinAddress.dustThresholdFor(it) })

            val sender = Sender(newKey())
            val utxos = fund(sender, listOf(60_000L, 25_000L, 40_000L))
            val amounts = listOf(11_000L, 12_000L, 13_000L, 14_000L, 15_000L)
            val built = OnchainZapBuilder.buildToScripts(sender.pubKey, scripts.zip(amounts), 2.0, utxos)
            val raw = sign(sender, built)
            assertAccepted(raw, built, 2.0, "five address types")
            val txid = broadcast(raw)

            assertEquals(
                addresses.zip(amounts).sortedBy { it.first },
                unspent(receiver).sortedBy { it.first },
                "the receiving wallet sees each payment at its address",
            )
            sweepToMiner(receiver)

            // The change came back to the sender's Taproot key, and quartz spends it again.
            assertTrue(built.changeSats > 0)
            val tx = rpc.call("getrawtransaction", txid, true).obj
            val change =
                tx["vout"]!!.arr.single { it.obj["scriptPubKey"]!!.obj["hex"]!!.str == sender.script.toHexKey() }
            assertEquals(built.changeSats, sats(change.obj["value"]!!))
            val changeUtxo = Utxo(txid, change.obj["n"]!!.str.toInt(), built.changeSats, confirmations = 1)
            val respend = OnchainZapBuilder.buildToScripts(sender.pubKey, listOf(minerScript to 5_000L), 1.0, listOf(changeUtxo))
            val respendRaw = sign(sender, respend)
            assertAccepted(respendRaw, respend, 1.0, "spending the change")
            broadcast(respendRaw)
        }

    @Test
    fun theDustLimitsAreCores() =
        withNode {
            val receiver = "quartz-$run-dust"
            createWallet(receiver)
            val scripts =
                listOf("legacy", "p2sh-segwit", "bech32", "bech32m")
                    .map { scriptOf(rpc.call("getnewaddress", "", it, wallet = receiver).str) } +
                    listOf(scriptOf(rpc.call("deriveaddresses", withChecksum("wsh(pk(${secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(newKey())).toHexKey()}))")).arr[0].str))

            val sender = Sender(newKey())
            val utxos = fund(sender, listOf(50_000L))
            val minerUtxo = rpc.call("listunspent", 1, wallet = miner).arr.first()

            scripts.forEach { script ->
                val dust = BitcoinAddress.dustThresholdFor(script)
                val label = "${script.toHexKey()} at $dust sats"

                // Quartz's minimum relays...
                val built = OnchainZapBuilder.buildToScripts(sender.pubKey, listOf(script to dust), 1.0, utxos)
                assertAccepted(sign(sender, built), built, 1.0, label)

                // ...and a sat less does not. Quartz refuses to build that, so Core's own wallet
                // signs it, from a miner coin with change back to the miner.
                val address = rpc.call("decodescript", script.toHexKey()).obj["address"]!!.str
                val input = mapOf("txid" to minerUtxo.obj["txid"]!!.str, "vout" to minerUtxo.obj["vout"]!!.str.toInt())
                val change = sats(minerUtxo.obj["amount"]!!) - (dust - 1) - 1_000
                val unsigned = rpc.call("createrawtransaction", listOf(input), listOf(mapOf(address to btc(dust - 1)), mapOf(minerAddress to btc(change)))).str
                val signed = rpc.call("signrawtransactionwithwallet", unsigned, wallet = miner).obj["hex"]!!.str
                val verdict = testAccept(signed)
                assertTrue(!verdict.allowed && verdict.reason == "dust", "$label: one sat less should be dust, Core said ${verdict.reason}")
            }
        }

    @Test
    fun sweepsTheWholeBalanceAtTheLowestFeeCoreRelays() =
        withNode {
            val minRelay = sats(rpc.call("getnetworkinfo").obj["relayfee"]!!) / 1000.0 // sat/vB
            listOf(minRelay, 1.0, 25.0).forEach { feeRate ->
                val sender = Sender(newKey())
                val utxos = fund(sender, listOf(30_000L, 12_345L, 7_777L))
                val max = OnchainZapBuilder.maxSpendableSats(utxos, feeRate)
                val built = OnchainZapBuilder.buildToScripts(sender.pubKey, listOf(minerScript to max), feeRate, utxos)
                assertEquals(0L, built.changeSats, "Max leaves no change")
                assertEquals(utxos.sumOf { it.valueSats }, max + built.feeSats)
                val raw = sign(sender, built)
                assertAccepted(raw, built, feeRate, "sweep at $feeRate sat/vB")
                broadcast(raw)
            }
        }

    @Test
    fun aSilentPaymentReachesAReceiverThatScansForIt() =
        withNode {
            // The receiver: one scan key, two spend keys (as a labelled address would have).
            val scanKey = newKey()
            val spendKeys = listOf(newKey(), newKey())
            val scanPub = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(scanKey))
            val spendPubs = spendKeys.map { secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(it)) }
            val addresses = spendPubs.map { SilentPaymentAddress.parse(SilentPaymentAddress.encode(scanPub, it)) }

            // Paid the way the app pays one: three of the wallet's coins, the ECDH share from its signer.
            val sender = Sender(newKey())
            val signer = NostrSignerInternal(KeyPair(sender.privKey))
            val utxos = fund(sender, listOf(20_000L, 15_000L, 9_000L))
            val recipients = listOf(addresses[0] to 6_000L, addresses[1] to 7_000L, addresses[0] to 8_000L)
            val built =
                runBlocking {
                    SilentPaymentBuilder.build(sender.pubKey, recipients, 2.0, utxos) { signer.silentPaymentShare(it) }
                }
            // More than one input, so the key sum and the smallest outpoint both matter.
            assertTrue(built.selectedUtxos.size >= 2, "spent ${built.selectedUtxos.size} input(s)")
            val raw = sign(sender, built)
            assertAccepted(raw, built, 2.0, "silent payment")
            val txid = broadcast(raw)

            // The receiver scans the mined transaction from its inputs alone (BIP-352's receiving
            // side, written here from the BIP rather than taken from the sender's code)...
            val found = scan(rpc.call("getrawtransaction", txid, 2).obj, scanKey, spendKeys)
            assertEquals(
                listOf(6_000L, 7_000L, 8_000L).sorted(),
                found.map { it.second }.sorted(),
                "the receiver finds every output paid to it",
            )

            // ...and Core's wallet, holding only the keys the scan derived, spends what it found.
            val wallet = "quartz-$run-silent"
            rpc.callNamed("createwallet", mapOf("wallet_name" to wallet, "blank" to true))
            importDescriptors(wallet, found.map { "rawtr(${wif(it.first)})" })
            assertEquals(found.map { it.second }.sorted(), unspent(wallet).map { it.second }.sorted())
            sweepToMiner(wallet)
        }

    /**
     * BIP-352 scanning of one transaction whose inputs are all key-path Taproot: the private key
     * of each output paid to ([scanKey], one of [spendKeys]), with its amount.
     */
    private fun scan(
        tx: Map<String, JsonElement>,
        scanKey: ByteArray,
        spendKeys: List<ByteArray>,
    ): List<Pair<ByteArray, Long>> {
        val inputs = tx["vin"]!!.arr.map { it.obj }
        val inputKeys =
            inputs.map {
                val script =
                    it["prevout"]!!
                        .obj["scriptPubKey"]!!
                        .obj["hex"]!!
                        .str
                        .hexToByteArray()
                assertTrue(script.size == 34 && script[0] == 0x51.toByte() && script[1] == 0x20.toByte(), "a Taproot input")
                // BIP-352 takes a Taproot input's key with even y.
                byteArrayOf(0x02) + script.copyOfRange(2, 34)
            }
        val sumKey = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyCombine(inputKeys.toTypedArray()))
        val smallestOutpoint =
            inputs
                .map { txid ->
                    txid["txid"]!!.str.hexToByteArray().reversedArray() + le32(txid["vout"]!!.str.toLong())
                }.minWith { a, b ->
                    a.indices.firstOrNull { a[it] != b[it] }?.let { (a[it].toInt() and 0xFF) - (b[it].toInt() and 0xFF) } ?: 0
                }
        val inputHash = taggedHash("BIP0352/Inputs", smallestOutpoint + sumKey)
        val secret = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubKeyTweakMul(sumKey, secp256k1Backend.privKeyTweakMul(inputHash, scanKey)))

        val outputs =
            tx["vout"]!!.arr.map { it.obj }.associate {
                it["scriptPubKey"]!!.obj["hex"]!!.str to sats(it["value"]!!)
            }
        val found = mutableListOf<Pair<ByteArray, Long>>()
        var k = 0
        while (true) {
            val t = taggedHash("BIP0352/SharedSecret", secret + be32(k))
            val hit =
                spendKeys.firstNotNullOfOrNull { b ->
                    val d = secp256k1Backend.privKeyTweakAdd(b, t)
                    val x = secp256k1Backend.pubKeyCompress(secp256k1Backend.pubkeyCreate(d)).copyOfRange(1, 33)
                    val script = (byteArrayOf(0x51, 0x20) + x).toHexKey()
                    outputs[script]?.let { d to it }
                } ?: break
            found += hit
            k++
        }
        if (found.isEmpty()) fail("no output of the transaction pays the receiver")
        return found
    }

    private fun taggedHash(
        tag: String,
        data: ByteArray,
    ): ByteArray {
        val t = sha256(tag.encodeToByteArray())
        return sha256(t + t + data)
    }

    private fun le32(n: Long) = ByteArray(4) { ((n ushr (8 * it)) and 0xFF).toByte() }

    private fun be32(n: Int) = ByteArray(4) { ((n ushr (8 * (3 - it))) and 0xFF).toByte() }
}
