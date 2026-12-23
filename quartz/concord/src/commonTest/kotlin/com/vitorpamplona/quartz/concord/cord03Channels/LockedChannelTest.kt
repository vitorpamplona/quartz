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
package com.vitorpamplona.quartz.concord.cord03Channels

import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip59Giftwrap.rumors.RumorAssembler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Locked Channels (CORD-03 §1, concord#27): the `locked` writer entry, scoped writer certificates
 * (`rcert`), the ledger's top-level `seal`, quiet spans at the read address, and the judge that reads
 * them, against the spec's test vector and ledgers written the way 03.md and examples.md §2.11 show.
 */
class LockedChannelTest {
    private val communityId = ByteArray(32) { 1 }
    private val channelId = ByteArray(32) { 2 }
    private val channelHex = channelId.toHexKey()
    private val certifierSecret = ByteArray(32) { 5 }
    private val certifier = KeyPair(certifierSecret).pubKey.toHexKey()
    private val minter = KeyPair().pubKey.toHexKey()
    private val writer1 = KeyPair().pubKey.toHexKey()
    private val writer2 = KeyPair().pubKey.toHexKey()
    private val writer3 = KeyPair().pubKey.toHexKey()
    private val member = KeyPair().pubKey.toHexKey()

    private val t0 = 1_722_500_000_000L
    private val tenMin = ConcordWritersLedger.LEDGER_SKEW_MS

    private fun writerEntry(
        at: Long,
        epoch: Long,
        pk: String,
        locked: String? = null,
    ) = """{"at":$at,"epoch":$epoch,"writer":"$pk","root":0,"by":"$minter","certifier":"$certifier"${locked?.let { ",\"locked\":$it" } ?: ""}}"""

    private fun ledger(
        vararg entries: String,
        seal: String? = null,
    ): ConcordWritersLedger {
        val json = """{"channel":"$channelHex","ledger":[${entries.joinToString(",")}]${seal?.let { ",\"seal\":$it" } ?: ""}}"""
        return assertNotNull(WritersLedgerDoc.parse(json), json).toLedger()
    }

    private fun rumor(
        kind: Int,
        author: String,
        ms: Long,
        vararg extra: Array<String>,
    ): Event =
        RumorAssembler.assembleRumor(
            author,
            ms / 1000,
            kind,
            arrayOf(arrayOf("channel", channelHex), arrayOf("epoch", "0"), arrayOf("ms", (ms % 1000).toString())) + extra,
            if (kind == 7) "+" else "hi",
        )

    @Test
    fun scopedCertificateMatchesTheSpecVector() {
        assertEquals("62c0a046dacce86ddd0343c6d3c7c79c2208ba0d9c9cf24a6d046d21d21f90f7", certifier)
        val writer = ByteArray(32) { 4 }
        val rights = ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS)
        assertEquals("131072", rights.toWire())
        val d = ConcordWritersLedger.scopedCertificateDigest(communityId, channelId, 3, writer, rights)
        assertEquals("14129a75435ce645cd6c76d170f4ad61e88f54c0168a2deed48c9213b5eba10c", d.toHexKey())
        assertEquals("418f80ff45b3122867c508997774858af6ab99bc12f18afb97ff2c99ad8a7db0", ConcordWritersLedger.certificateEventId(certifier, d).toHexKey())
        val sig = "ec9f4cf12a0f5f09f199fdf776e4416859531e60e70c66ec477711c1f184fad59c913e6378b2be73d632c17223dc70a9acfcc930bd351bac461e2b521682c145"
        assertTrue(ConcordWritersLedger.verifyScopedCertificate(communityId, channelId, 3, writer.toHexKey(), rights, certifier, sig))
        // The same signature covers neither other rights nor a whole certificate.
        assertFalse(ConcordWritersLedger.verifyScopedCertificate(communityId, channelId, 3, writer.toHexKey(), ConcordPermissions.of(ConcordPermissions.CONNECT), certifier, sig))
        assertFalse(ConcordWritersLedger.verifyCertificate(communityId, channelId, 3, writer.toHexKey(), certifier, sig))
        val mine = ConcordWritersLedger.signScopedCertificate(communityId, channelId, 3, writer.toHexKey(), rights, certifierSecret, certifier)
        assertTrue(ConcordWritersLedger.verifyScopedCertificate(communityId, channelId, 3, writer.toHexKey(), rights, certifier, mine))
    }

    @Test
    fun readsRcertTagsOnWritesAndDeliveries() {
        val sig = "ab".repeat(64)
        val ok = rumor(7, member, t0, arrayOf("rcert", sig, "131072"))
        assertEquals(ScopedCertificate(sig, ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS)), ConcordWritersLedger.rcertOf(ok))
        assertNull(ConcordWritersLedger.rcertOf(rumor(7, member, t0, arrayOf("rcert", sig, "0131072"))), "a leading zero is no u64")
        assertNull(ConcordWritersLedger.rcertOf(rumor(7, member, t0, arrayOf("rcert", sig, "18446744073709551616"))), "past u64")
        assertNull(ConcordWritersLedger.rcertOf(rumor(7, member, t0, arrayOf("rcert", "ab", "1"))))
        assertEquals("18446744073709551615", ConcordWritersLedger.rcertOf(rumor(7, member, t0, arrayOf("rcert", sig, "18446744073709551615")))!!.rights.toWire())
    }

    @Test
    fun scopedCertificateCoversReactionsCallsAndDeletionsNeverPosts() {
        val reactions = ScopedCertificate("00".repeat(64), ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS))
        assertTrue(reactions.covers(7))
        assertTrue(reactions.covers(5))
        assertFalse(reactions.covers(23313))
        assertFalse(reactions.covers(9))
        assertFalse(reactions.covers(1111))
        assertFalse(reactions.covers(23311), "never typing")
        assertFalse(ScopedCertificate("00".repeat(64), ConcordPermissions.ALL).covers(9), "never a post, whatever its bits")
        val none = ScopedCertificate("00".repeat(64), ConcordPermissions.NONE)
        assertTrue(none.covers(5), "a deletion always")
        assertFalse(none.covers(7))
    }

    @Test
    fun onlyLockedTrueLocksAWindow() {
        assertTrue(ledger(writerEntry(t0, 1, writer1, "true")).isLocked)
        assertFalse(ledger(writerEntry(t0, 1, writer1, "false")).isLocked)
        assertFalse(ledger(writerEntry(t0, 1, writer1, "\"true\"")).isLocked)
        assertFalse(ledger(writerEntry(t0, 1, writer1, "1")).isLocked)
        assertFalse(ledger(writerEntry(t0, 1, writer1)).isLocked)
        // A value this reader doesn't take is carried verbatim, so the chain rule still compares it.
        val doc = WritersLedgerDoc.parse("""{"channel":"$channelHex","ledger":[${writerEntry(t0, 1, writer1, "\"yes\"")}]}""")!!
        assertEquals(
            "\"yes\"",
            doc.entries
                .single()
                .extra["locked"]
                .toString(),
        )
    }

    @Test
    fun readsTheSealAndCarriesOneItCannotRead() {
        val page = "cd".repeat(32)
        val good = ledger(writerEntry(t0, 1, writer1, "true"), seal = """{"page":"$page","read":2,"until":${t0 + tenMin},"run":$t0,"count":3}""")
        assertEquals(ConcordHistorySeal(page, 2, t0 + tenMin, t0, 3), good.seal)
        assertEquals(ConcordHistorySeal(null, 0, t0, t0, 0), ledger(writerEntry(t0, 1, writer1, "true"), seal = """{"page":null,"read":0,"until":$t0,"run":$t0,"count":0}""").seal)
        // Past ten minutes into its run, or a field short, it reads as none, and rides on as an unknown field.
        val far = """{"page":"$page","read":2,"until":${t0 + tenMin + 1},"run":$t0,"count":3}"""
        assertNull(ledger(writerEntry(t0, 1, writer1, "true"), seal = far).seal)
        assertNull(ledger(writerEntry(t0, 1, writer1, "true"), seal = """{"page":"$page","read":2,"until":$t0,"count":3}""").seal)
        assertNull(ledger(writerEntry(t0, 1, writer1, "true"), seal = """{"page":"xyz","read":2,"until":$t0,"run":$t0,"count":3}""").seal)
        val doc = WritersLedgerDoc.parse("""{"channel":"$channelHex","ledger":[${writerEntry(t0, 1, writer1, "true")}],"seal":$far}""")!!
        assertTrue(doc.extra.containsKey("seal"))
        // A sealing edition appends an entry of no known kind: it moves nothing.
        val sealed = ledger(writerEntry(t0, 1, writer1, "true"), """{"at":${t0 + 1000},"sealed":3}""")
        assertTrue(sealed.isLocked)
        assertNull(sealed.live?.toMs)
    }

    @Test
    fun quietSpansRunFromTenMinutesIntoALockedRunToTheFirstWindowThatIsnt() {
        val t1 = t0 + 3 * tenMin
        val t2 = t0 + 6 * tenMin
        val l = ledger(writerEntry(t0, 1, writer1, "true"), writerEntry(t1, 2, writer2, "true"), """{"at":$t2,"open":true}""")
        // One run across two Locked windows; the reopen ends it.
        assertEquals(listOf(ConcordQuietSpan(t0 + tenMin, t2)), l.quietSpans)
        assertFalse(l.readAddressQuiet(t0 + tenMin - 1), "a client that hadn't read the lock posted there")
        assertTrue(l.readAddressQuiet(t0 + tenMin))
        assertTrue(l.readAddressQuiet(t2 - 1))
        assertFalse(l.readAddressQuiet(t2))
        assertTrue(l.lockedAt(t1))
        assertFalse(l.lockedAt(t2))
        assertNull(l.liveRunStartMs)

        val live = ledger(writerEntry(t0, 1, writer1), writerEntry(t1, 2, writer2, "true"), writerEntry(t2, 3, writer3, "true"))
        assertEquals(listOf(ConcordQuietSpan(t1 + tenMin, null)), live.quietSpans)
        assertEquals(t1, live.liveRunStartMs)
        assertTrue(live.isLocked)
        assertFalse(live.lockedAt(t0))

        // The seal's run holds its quiet span even once the run's early entries retire.
        val sealOnly = ledger(writerEntry(t2, 3, writer3, "true"), seal = """{"page":null,"read":0,"until":${t0 + tenMin},"run":$t0,"count":0}""")
        assertEquals(listOf(ConcordQuietSpan(t0 + tenMin, null)), sealOnly.quietSpans)
    }

    @Test
    fun readRangeSkipsQuietSpansAndStopsAtTheSeal() {
        val t1 = t0 + 3 * tenMin
        val l = ledger(writerEntry(t0, 1, writer1, "true"), """{"at":$t1,"open":true}""", seal = """{"page":null,"read":0,"until":${t0 + tenMin},"run":$t0,"count":0}""")
        // Above the run: down to where it went quiet's end.
        assertEquals(t1..(t1 + 5000), l.readRange(t1 + 5000))
        // Inside the quiet span: lowered to below it, where the seal already reaches.
        assertNull(l.readRange(t0 + 2 * tenMin))
        assertNull(l.readRange(t0), "below the seal nothing is read by date")
        assertTrue(l.readAddressGated((t0 + tenMin) / 1000 + 1))
        assertTrue(l.readAddressGated(t0 / 1000), "wholly below the seal")
        assertFalse(l.readAddressGated(t0 / 1000, sealed = true), "unless the seal names it")
        assertFalse(l.readAddressGated(t1 / 1000))
    }

    private fun stands(
        l: ConcordWritersLedger,
        write: Event,
        window: WriterWindow?,
        maySendKind: Boolean = false,
        manages: Boolean = false,
    ) = l.stands(communityId, write, window, isOwner = false, isBanned = false, manages = manages, maySendKind = maySendKind)

    @Test
    fun aLockedWindowJudgesReactionsAndDeletionsOnTheirCertificates() {
        val l = ledger(writerEntry(t0, 1, writer1, "true"))
        val w = l.live!!
        val at = t0 + 2 * tenMin
        val reacts = ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS)
        val calls = ConcordPermissions.of(ConcordPermissions.CONNECT)
        val rcert = ConcordWritersLedger.signScopedCertificate(communityId, channelId, 1, member, reacts, certifierSecret, certifier)
        val ccert = ConcordWritersLedger.signScopedCertificate(communityId, channelId, 1, member, calls, certifierSecret, certifier)
        val wcert = ConcordWritersLedger.signCertificate(communityId, channelId, 1, member, certifierSecret, certifier)

        assertTrue(stands(l, rumor(7, member, at, arrayOf("rcert", rcert, reacts.toWire())), w))
        assertTrue(stands(l, rumor(5, member, at, arrayOf("rcert", ccert, calls.toWire())), w), "a deletion on any scoped certificate")
        assertFalse(stands(l, rumor(7, member, at, arrayOf("rcert", ccert, calls.toWire())), w), "CONNECT doesn't cover a reaction")
        assertFalse(stands(l, rumor(9, member, at, arrayOf("rcert", rcert, reacts.toWire())), w), "a scoped certificate never covers a post")
        assertFalse(stands(l, rumor(7, member, at, arrayOf("rcert", rcert, ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS, ConcordPermissions.CONNECT).toWire())), w), "rights the signature doesn't cover")
        assertTrue(stands(l, rumor(9, member, at, arrayOf("wcert", wcert)), w))
        assertTrue(stands(l, rumor(7, member, at, arrayOf("wcert", wcert)), w), "a whole certificate covers every write")
        assertFalse(stands(l, rumor(7, member, at), w))

        // At the read address, nothing a Locked window moved stands, a reaction included.
        assertFalse(stands(l, rumor(7, member, at), null))
        assertFalse(stands(l, rumor(5, member, at), null))
        assertFalse(stands(l, rumor(9, member, at), null))
        // A manager's still does.
        assertTrue(stands(l, rumor(9, member, at), null, manages = true))
    }

    @Test
    fun aWindowThatGatesPostingAloneKeepsReactionsAtTheReadAddress() {
        val l = ledger(writerEntry(t0, 1, writer1))
        val at = t0 + 2 * tenMin
        assertTrue(stands(l, rumor(7, member, at), null))
        assertTrue(stands(l, rumor(5, member, at), null))
        assertTrue(stands(l, rumor(23313, member, at), null))
        assertFalse(stands(l, rumor(9, member, at), null))
        // A member the Channel lets post, crossing the move, is let in for ten minutes.
        assertTrue(stands(l, rumor(9, member, t0 + tenMin - 1), null, maySendKind = true))
        assertFalse(stands(l, rumor(9, member, t0 + tenMin), null, maySendKind = true))
    }

    @Test
    fun aWriterAddressPostStandsAfterReopeningOnlyFromItsWindowsStart() {
        val t1 = t0 + 3 * tenMin
        val l = ledger(writerEntry(t0, 1, writer1), """{"at":$t1,"open":true}""")
        val w = l.windows.single()
        // Reopened: anyone may post then, so the retired writer address takes it uncertified.
        assertTrue(stands(l, rumor(9, member, t1 + 5), w))
        // Dated before the window began, nobody held the key: it needs a certificate.
        assertFalse(stands(l, rumor(9, member, t0 - 5), w))
        val wcert = ConcordWritersLedger.signCertificate(communityId, channelId, 1, member, certifierSecret, certifier)
        assertTrue(stands(l, rumor(9, member, t0 - 5, arrayOf("wcert", wcert)), w), "a certificate stands however early")
    }

    @Test
    fun theQuietSpanTakesNothingAtTheReadAddressButTheOwnersAndManagers() {
        val l = ledger(writerEntry(t0, 1, writer1, "true"))
        val at = t0 + 2 * tenMin
        assertFalse(stands(l, rumor(9, member, at), null, maySendKind = true))
        assertTrue(l.stands(communityId, rumor(9, member, at), null, isOwner = true, isBanned = false, manages = false, maySendKind = false))
        assertTrue(stands(l, rumor(9, member, at), null, manages = true))
        assertFalse(l.stands(communityId, rumor(9, member, at), null, isOwner = false, isBanned = true, manages = true, maySendKind = true), "a banned author's never")
    }

    @Test
    fun ridesTheWriterAddress() {
        assertFalse(ConcordWritersLedger.ridesWriterAddress(7, false))
        assertFalse(ConcordWritersLedger.ridesWriterAddress(5, false))
        assertFalse(ConcordWritersLedger.ridesWriterAddress(23313, false))
        assertFalse(ConcordWritersLedger.ridesWriterAddress(23314, false))
        assertTrue(ConcordWritersLedger.ridesWriterAddress(9, false))
        assertTrue(ConcordWritersLedger.ridesWriterAddress(23311, false))
        for (k in listOf(5, 7, 9, 23313, 23314)) assertTrue(ConcordWritersLedger.ridesWriterAddress(k, true))
        assertEquals(ConcordPermissions.ADD_REACTIONS, ConcordWritersLedger.writerBit(7))
        assertEquals(ConcordPermissions.CONNECT, ConcordWritersLedger.writerBit(23314))
        assertNull(ConcordWritersLedger.writerBit(5))
        assertEquals(ConcordPermissions.SEND_MESSAGES, ConcordWritersLedger.writerBit(1111))
    }
}
