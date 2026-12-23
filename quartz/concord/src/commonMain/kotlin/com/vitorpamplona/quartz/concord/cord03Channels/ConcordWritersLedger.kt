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

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.concord.cord03Channels.tags.MsTag
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordPermissions
import com.vitorpamplona.quartz.concord.crypto.ConcordLabels
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArrayOrNull
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.utils.Secp256k1Instance

/**
 * One window in which a restricted Channel's posts go to a **writer address** (CORD-03 §1): the
 * writer [epoch], its address [writerPubKey] (`group_key("concord/channel-writer", writer_secret,
 * channel_id, epoch).pk`, which signs the wraps; the Channel's read key still encrypts them), and
 * the [certifier] whose signatures vouch for its writers. The window runs from [fromMs], inclusive,
 * to [toMs], exclusive (null while it is the live window).
 */
data class WriterWindow(
    val epoch: Long,
    val writerPubKey: HexKey,
    val fromMs: Long,
    val toMs: Long?,
    val certifier: HexKey?,
    val root: Long?,
    /**
     * Whether the window is **Locked** (CORD-03 §1, `"locked": true`): every write moves to its
     * address, reactions, deletions and calls included. A retired window keeps no flag.
     */
    val locked: Boolean = false,
) {
    @Deprecated("Use the primary constructor. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    constructor(
        epoch: Long,
        writerPubKey: HexKey,
        fromMs: Long,
        toMs: Long?,
        certifier: HexKey?,
        root: Long?,
    ) : this(epoch, writerPubKey, fromMs, toMs, certifier, root, false)

    @Deprecated("Use copy with locked. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    fun copy(
        epoch: Long = this.epoch,
        writerPubKey: HexKey = this.writerPubKey,
        fromMs: Long = this.fromMs,
        toMs: Long? = this.toMs,
        certifier: HexKey? = this.certifier,
        root: Long? = this.root,
    ): WriterWindow = WriterWindow(epoch, writerPubKey, fromMs, toMs, certifier, root, locked)

    /** Whether [ms] falls in this window: from [fromMs], inclusive, to [toMs], exclusive. */
    fun holds(ms: Long): Boolean = ms >= fromMs && (toMs == null || ms < toMs)
}

/**
 * A Channel's newest **seal** (CORD-03 §1, the ledger's top-level `seal`): what its read address
 * held before [untilMs] is exactly the wrap ids its seal pages list, from the first, [page] (null
 * for a seal of nothing), opened under read epoch [readEpoch]. [runMs] is the start of the run of
 * Locked windows it sealed; [untilMs] is never more than ten minutes past it. [count] is how many
 * ids the chain names.
 */
data class ConcordHistorySeal(
    val page: HexKey?,
    val readEpoch: Long,
    val untilMs: Long,
    val runMs: Long,
    val count: Long,
)

/**
 * A stretch of dates in which a Locked Channel's read address holds nothing a reader needs (CORD-03
 * §1 "Quiet spans"): from [fromMs], inclusive, to [toMs], exclusive, null while the run goes on.
 */
data class ConcordQuietSpan(
    val fromMs: Long,
    val toMs: Long?,
) {
    fun holds(ms: Long): Boolean = ms >= fromMs && (toMs == null || ms < toMs)
}

/**
 * A **scoped** writer certificate (CORD-03 §1), `["rcert", <signature hex>, <rights decimal>]` on a
 * write: the certifier's signature for one member of a Locked Channel who may react or join calls
 * but not post, covering only the writes [rights] names (a subset of ADD_REACTIONS and CONNECT,
 * possibly none) and deletions, never a post.
 */
data class ScopedCertificate(
    val signature: HexKey,
    val rights: ConcordPermissions,
) {
    /** Whether it covers a write of [kind] (CORD-03 §1): a deletion always, a post never. */
    fun covers(kind: Int): Boolean {
        val bit = ConcordWritersLedger.writerBit(kind) ?: return true
        return bit != ConcordPermissions.SEND_MESSAGES && rights.has(bit)
    }
}

/**
 * A `stop` entry (CORD-03 §1): from [fromMs] (the departure it records, or else its own [atMs]) the
 * certificate gave [member] vouches for nothing at the writer [epochs] it applies to: the epoch whose
 * writer entry it follows, or, for a stop written before the ledger's first moving entry, every
 * retired window whose bounds hold its [atMs] (Armada `stopped`).
 */
data class WriterStop(
    val atMs: Long,
    val member: HexKey,
    val fromMs: Long,
    val epochs: Set<Long>,
)

/**
 * A restricted Channel's Writers ledger (CORD-03 §1, vsk 18 at `writers_locator(community_id,
 * channel_id)`), folded to its head: every writer window, live and retired, the stops, and whether
 * the Channel posts at a writer address now ([isRestricted]).
 */
data class ConcordWritersLedger(
    val channelIdHex: HexKey,
    val windows: List<WriterWindow>,
    val stops: List<WriterStop>,
    /** True while the newest moving entry is a writer entry: posts go to [live]'s address. */
    val isRestricted: Boolean,
    /** The Channel's newest seal of its read address (CORD-03 §1), null when none reads whole. */
    val seal: ConcordHistorySeal? = null,
    /** When the read address holds nothing a reader needs ([ConcordQuietSpan]), sorted and disjoint. */
    val quietSpans: List<ConcordQuietSpan> = emptyList(),
    /** When the live run of Locked windows began, while the live window is Locked. */
    val liveRunStartMs: Long? = null,
) {
    @Deprecated("Use the primary constructor. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    constructor(
        channelIdHex: HexKey,
        windows: List<WriterWindow>,
        stops: List<WriterStop>,
        isRestricted: Boolean,
    ) : this(channelIdHex, windows, stops, isRestricted, null, emptyList(), null)

    @Deprecated("Use copy with the Locked Channel fields. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    fun copy(
        channelIdHex: HexKey = this.channelIdHex,
        windows: List<WriterWindow> = this.windows,
        stops: List<WriterStop> = this.stops,
        isRestricted: Boolean = this.isRestricted,
    ): ConcordWritersLedger = ConcordWritersLedger(channelIdHex, windows, stops, isRestricted, seal, quietSpans, liveRunStartMs)

    /** The live writer window, or null while the Channel posts at its read address. */
    val live: WriterWindow? get() = if (isRestricted) windows.lastOrNull { it.toMs == null } else null

    /** Whether the live window is Locked (CORD-03 §1): every write lands at its writer address now. */
    val isLocked: Boolean get() = live?.locked == true

    /** Whether [ms] falls in a Locked window the ledger still holds whole; a retired window keeps no flag. */
    fun lockedAt(ms: Long): Boolean = windows.any { it.locked && it.holds(ms) }

    /** Whether nothing a reader needs sits at the read address at [ms] (a quiet span, CORD-03 §1). */
    fun readAddressQuiet(ms: Long): Boolean = quietSpans.any { it.holds(ms) }

    /**
     * Whether a wrap at the read address dated [wrapCreatedAtSec] (whole seconds, as relays date it)
     * is never worth opening (CORD-03 §1): inside a quiet span, or wholly below the [seal]'s `until`
     * unless the seal names it ([sealed], the wrap ids this reader walked the seal's pages to). A
     * wrap in the seal's own second is opened and judged by its rumor's time.
     */
    fun readAddressGated(
        wrapCreatedAtSec: Long,
        sealed: Boolean = false,
    ): Boolean {
        if (sealed) return false
        val at = wrapCreatedAtSec * 1000
        if (readAddressQuiet(at)) return true
        val until = seal?.untilMs ?: return false
        return at + 999 < until
    }

    /** Whether the read address takes a post dated [ms]: outside every writer window, live or retired (CORD-03 §1). */
    fun readAddressTakes(ms: Long): Boolean = windows.none { it.holds(ms) }

    /**
     * The dates at or below [topMs] the read address is read by date over, `[floor, top]` (CORD-03
     * §1, Vector `read_range`): the top lowered out of any quiet span, the floor the nearest quiet
     * span's end below it or the seal's `until`. Null when nothing above the seal is left to read.
     */
    fun readRange(topMs: Long): LongRange? {
        var top = topMs
        val inside = quietSpans.firstOrNull { it.holds(top) }
        if (inside != null) {
            if (inside.fromMs == 0L) return null
            top = inside.fromMs - 1
        }
        val below = quietSpans.mapNotNull { s -> s.toMs?.takeIf { it <= top } }.maxOrNull() ?: 0L
        val floor = maxOf(below, seal?.untilMs ?: 0L)
        return if (floor <= top) floor..top else null
    }

    /** Whether a write of [kind] dated [ms] belongs at a writer address: every kind in a Locked window, else all but reactions, deletions and calls. */
    fun ridesWriterAddress(
        kind: Int,
        ms: Long,
    ): Boolean = ridesWriterAddress(kind, lockedAt(ms) || readAddressQuiet(ms))

    /** Every writer address the ledger names, live or retired: what a reader subscribes to (CORD-03 §3). */
    fun writerAddresses(): List<HexKey> = windows.map { it.writerPubKey }

    /** The window whose address is [writerPubKey], or null. */
    fun windowAt(writerPubKey: HexKey): WriterWindow? = windows.firstOrNull { it.writerPubKey.equals(writerPubKey, ignoreCase = true) }

    /**
     * Whether a `stop` naming [member] applies to [window] by [postMs] (Armada `stopped`): only a stop
     * written for that window's epoch counts, so two windows meeting at one millisecond never share one.
     */
    fun isStopped(
        window: WriterWindow,
        member: HexKey,
        postMs: Long,
    ): Boolean = stops.any { s -> window.epoch in s.epochs && s.member.equals(member, ignoreCase = true) && s.fromMs <= postMs }

    /**
     * Whether a post at [window]'s writer address stands (CORD-03 §1): while the read address takes
     * posts and dated at or past the window's start; or dated before the window ends, carrying a
     * certificate the window's certifier signed for its [author] (a window naming no certifier is
     * judged on its time alone), and dated before any `stop` naming the author there. A post by the
     * owner, or by an unbanned MANAGE_CHANNELS holder ([privileged]), always stands. [postMs] is the
     * post's time in milliseconds (CORD-02 §4). [stands] judges any write, a Locked window's included.
     */
    fun postStands(
        communityId: ByteArray,
        window: WriterWindow,
        author: HexKey,
        postMs: Long,
        certificate: String?,
        privileged: Boolean,
    ): Boolean = privileged || writeStandsAt(communityId, window, author, KIND_CHAT, postMs, certificate, null)

    /**
     * Whether a write at [window]'s writer address stands by the ledger (CORD-03 §1): while the read
     * address takes posts and dated at or past the window's start (before it, nobody held the key);
     * or dated before the window ends, not stopped, and, where the window names a certifier,
     * carrying a certificate that covers it: a whole one ([wholeCertificate], the first `wcert`)
     * covers every write, a [scoped] one (the first `rcert`) only what [ScopedCertificate.covers].
     * [verify] checks one signature; pass a cached check to spare repeated point arithmetic.
     */
    fun writeStandsAt(
        communityId: ByteArray,
        window: WriterWindow,
        author: HexKey,
        kind: Int,
        ms: Long,
        wholeCertificate: String?,
        scoped: ScopedCertificate?,
        verify: (CertificateClaim) -> Boolean = { it.verify() },
    ): Boolean {
        if (readAddressTakes(ms) && ms >= window.fromMs) return true
        if (window.toMs != null && ms >= window.toMs) return false
        if (isStopped(window, author, ms)) return false
        val certifier = window.certifier ?: return true
        val channelId = channelIdHex.hexToByteArray()
        if (wholeCertificate != null && verify(CertificateClaim(communityId, channelId, window.epoch, author, certifier, wholeCertificate, null))) return true
        return scoped != null && scoped.covers(kind) && verify(CertificateClaim(communityId, channelId, window.epoch, author, certifier, scoped.signature, scoped.rights))
    }

    /**
     * A restricted Channel's judge (CORD-03 §1, Vector's `Judge`, Armada `writerJudge`): whether
     * [rumor], opened at [window]'s writer address or, when null, at the read address, stands.
     *
     * By the ledger: at the read address, a write that doesn't ride a writer address at its date
     * (reactions, deletions and calls outside a Locked window or quiet span), or any write while the
     * read address takes posts and its date is outside a quiet span; at a writer address,
     * [writeStandsAt]. By the Roster: the owner's always; and from a member ([isMember]) not away
     * then ([departedAt]), one who manages the Channel ([manages]: unbanned MANAGE_CHANNELS), or one
     * the Channel lets make it ([maySendKind]: the bit its kind needs, [writerBit]) dated less than
     * ten minutes past the ledger entry that moved its address. A banned author's never stands.
     */
    fun stands(
        communityId: ByteArray,
        rumor: Event,
        window: WriterWindow?,
        isOwner: Boolean,
        isBanned: Boolean,
        manages: Boolean,
        maySendKind: Boolean,
        isMember: Boolean = true,
        departedAt: (Long) -> Boolean = { false },
        verify: (CertificateClaim) -> Boolean = { it.verify() },
    ): Boolean {
        if (isOwner) return true
        if (isBanned) return false
        val ms = MsTag.orderingMs(rumor.createdAt, rumor.tags) ?: return false
        val byLedger =
            if (window == null) {
                val quiet = readAddressQuiet(ms)
                !ridesWriterAddress(rumor.kind, lockedAt(ms) || quiet) || (readAddressTakes(ms) && !quiet)
            } else {
                writeStandsAt(communityId, window, rumor.pubKey, rumor.kind, ms, wcertOf(rumor), rcertOf(rumor), verify) && !departedAt(ms)
            }
        if (byLedger) return true
        if (!isMember || departedAt(ms)) return false
        if (manages) return true
        return isRestricted && maySendKind && crossedAMove(ms, window)
    }

    /** Whether [ms] is less than ten minutes past the entry that moved posts to [window] (or, at the read address, to any writer address). */
    private fun crossedAMove(
        ms: Long,
        window: WriterWindow?,
    ): Boolean {
        fun justPast(edge: Long) = edge <= ms && ms - edge < LEDGER_SKEW_MS
        return if (window == null) windows.any { justPast(it.fromMs) } else windows.any { it.epoch == window.epoch && it.toMs != null && justPast(it.toMs) }
    }

    /** One certificate to check: whole when [rights] is null, scoped to [rights] otherwise (CORD-03 §1). */
    class CertificateClaim(
        val communityId: ByteArray,
        val channelId: ByteArray,
        val epoch: Long,
        val writer: HexKey,
        val certifier: HexKey,
        val signature: String,
        val rights: ConcordPermissions?,
    ) {
        /** A key naming this claim, for a verdict cache. */
        val cacheKey: String get() = "${channelId.toHexKey()}:$epoch:${writer.lowercase()}:${certifier.lowercase()}:${rights?.toWire() ?: "w"}:${signature.lowercase()}"

        fun verify(): Boolean =
            if (rights == null) {
                verifyCertificate(communityId, channelId, epoch, writer, certifier, signature)
            } else {
                verifyScopedCertificate(communityId, channelId, epoch, writer, rights, certifier, signature)
            }
    }

    companion object {
        const val MAX_ENTRIES = 64
        const val MAX_RETIRED = 64

        /** How far past a ledger entry a client that hadn't read it may still act on the ledger before it, and where a seal's reach and a quiet span begin (CORD-03 §1). */
        const val LEDGER_SKEW_MS = 10 * 60_000L

        /**
         * Whether a write of [kind] moves to the writer address with posting (CORD-03 §1, Vector
         * `rides_writer_address`): reactions, deletions, voice presence and directives stay at the
         * read address, except while [locked], when everything moves.
         */
        fun ridesWriterAddress(
            kind: Int,
            locked: Boolean,
        ): Boolean = locked || (kind != KIND_REACTION && kind != KIND_DELETION && kind != KIND_VOICE_PRESENCE && kind != KIND_VOICE_DIRECTIVE)

        /**
         * The CORD-04 bit a write of [kind] needs at a writer address (CORD-03 §1): ADD_REACTIONS for
         * a reaction, CONNECT for voice presence and directives, SEND_MESSAGES for everything else; null
         * for a deletion, which its signer's authority judges as everywhere.
         */
        fun writerBit(kind: Int): Int? =
            when (kind) {
                KIND_REACTION -> ConcordPermissions.ADD_REACTIONS
                KIND_VOICE_PRESENCE, KIND_VOICE_DIRECTIVE -> ConcordPermissions.CONNECT
                KIND_DELETION -> null
                else -> ConcordPermissions.SEND_MESSAGES
            }

        /** The bits a scoped certificate may carry: ADD_REACTIONS and CONNECT (CORD-03 §1). */
        val SCOPED_BITS: ConcordPermissions = ConcordPermissions.of(ConcordPermissions.ADD_REACTIONS, ConcordPermissions.CONNECT)

        private const val KIND_CHAT = 9
        private const val KIND_REACTION = 7
        private const val KIND_DELETION = 5
        private const val KIND_VOICE_PRESENCE = 23313
        private const val KIND_VOICE_DIRECTIVE = 23314

        /**
         * Reads a ledger edition's [content] for the Channel at coordinate [entityIdHex] of the
         * Community [communityId], or null when it is malformed (CORD-03 §1 lists every way).
         */
        fun parse(
            content: String,
            communityId: ByteArray,
            entityIdHex: String,
        ): ConcordWritersLedger? {
            val doc = WritersLedgerDoc.parse(content) ?: return null
            if (!doc.isAt(communityId, entityIdHex)) return null
            return doc.toLedger()
        }

        /**
         * A writer certificate's digest (CORD-03 §1): `sha256("concord/writer-cert" ‖ community_id ‖
         * channel_id ‖ epoch_be[8] ‖ writer)`.
         */
        fun certificateDigest(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: ByteArray,
        ): ByteArray {
            val epochBytes = ByteArray(8)
            for (i in 0 until 8) epochBytes[i] = (epoch ushr (56 - 8 * i)).toByte()
            return sha256(ConcordLabels.WRITER_CERT.encodeToByteArray() + communityId + channelId + epochBytes + writer)
        }

        /** The id of the never-published kind-3320 event a certifier signs for a certificate (CORD-03 §1). */
        fun certificateEventId(
            certifier: HexKey,
            digest: ByteArray,
        ): ByteArray = EventHasher.hashIdBytes(certifier.lowercase(), 0, KIND_CERTIFICATE_PREIMAGE, arrayOf(arrayOf("digest", digest.toHexKey())), "")

        /** Kind of the writer certificate's preimage event, never published (CORD-02 Appendix B). */
        const val KIND_CERTIFICATE_PREIMAGE = 3320

        /** Whether [signatureHex] is [certifier]'s certificate for [writer] at [epoch] of the Channel. */
        fun verifyCertificate(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: HexKey,
            certifier: HexKey,
            signatureHex: String,
        ): Boolean {
            val sig = signatureHex.hexToByteArrayOrNull()?.takeIf { it.size == 64 } ?: return false
            val writerBytes = writer.hexToByteArrayOrNull()?.takeIf { it.size == 32 } ?: return false
            val certifierBytes = certifier.hexToByteArrayOrNull()?.takeIf { it.size == 32 } ?: return false
            val id = certificateEventId(certifier, certificateDigest(communityId, channelId, epoch, writerBytes))
            return try {
                Secp256k1Instance.verifySchnorr(sig, id, certifierBytes)
            } catch (_: Exception) {
                false
            }
        }

        /** Signs a writer certificate for [writer] at [epoch] with the certifier's [certifierSecret]. */
        fun signCertificate(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: HexKey,
            certifierSecret: ByteArray,
            certifierPubKey: HexKey,
        ): String {
            val id = certificateEventId(certifierPubKey, certificateDigest(communityId, channelId, epoch, writer.hexToByteArray()))
            return Secp256k1Instance.signSchnorr(id, certifierSecret).toHexKey()
        }

        /**
         * A scoped writer certificate's digest (CORD-03 §1): `sha256("concord/writer-cert-scoped" ‖
         * community_id ‖ channel_id ‖ epoch_be[8] ‖ writer ‖ rights_be[8])`.
         */
        fun scopedCertificateDigest(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: ByteArray,
            rights: ConcordPermissions,
        ): ByteArray = sha256(ConcordLabels.WRITER_CERT_SCOPED.encodeToByteArray() + communityId + channelId + be8(epoch) + writer + be8(rights.bits.toLong()))

        private fun be8(v: Long): ByteArray {
            val out = ByteArray(8)
            for (i in 0 until 8) out[i] = (v ushr (56 - 8 * i)).toByte()
            return out
        }

        /** Whether [signatureHex] is [certifier]'s scoped certificate for [writer] at [epoch] of the Channel, for [rights]. */
        fun verifyScopedCertificate(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: HexKey,
            rights: ConcordPermissions,
            certifier: HexKey,
            signatureHex: String,
        ): Boolean {
            val sig = signatureHex.hexToByteArrayOrNull()?.takeIf { it.size == 64 } ?: return false
            val writerBytes = writer.hexToByteArrayOrNull()?.takeIf { it.size == 32 } ?: return false
            val certifierBytes = certifier.hexToByteArrayOrNull()?.takeIf { it.size == 32 } ?: return false
            val id = certificateEventId(certifier, scopedCertificateDigest(communityId, channelId, epoch, writerBytes, rights))
            return try {
                Secp256k1Instance.verifySchnorr(sig, id, certifierBytes)
            } catch (_: Exception) {
                false
            }
        }

        /** Signs a scoped certificate for [writer] at [epoch], covering [rights], with the certifier's [certifierSecret]. */
        fun signScopedCertificate(
            communityId: ByteArray,
            channelId: ByteArray,
            epoch: Long,
            writer: HexKey,
            rights: ConcordPermissions,
            certifierSecret: ByteArray,
            certifierPubKey: HexKey,
        ): String {
            val id = certificateEventId(certifierPubKey, scopedCertificateDigest(communityId, channelId, epoch, writer.hexToByteArray(), rights))
            return Secp256k1Instance.signSchnorr(id, certifierSecret).toHexKey()
        }

        /** The `rcert` tag name: a Locked Channel write's scoped certificate, and a delivery's (CORD-03 §1). */
        const val RCERT = "rcert"

        /**
         * A write's scoped certificate: its first `rcert` tag, `["rcert", <128 hex>, <u64 decimal>]`,
         * a malformed one counting as none.
         */
        fun rcertOf(rumor: Event): ScopedCertificate? {
            val t = rumor.tags.firstOrNull { it.isNotEmpty() && it[0] == RCERT } ?: return null
            val sig = t.getOrNull(1)?.takeIf { it.length == 128 && it.hexToByteArrayOrNull() != null } ?: return null
            val rights = t.getOrNull(2)?.let(::u64Decimal) ?: return null
            return ScopedCertificate(sig.lowercase(), ConcordPermissions(rights))
        }

        /** The `rcert` tag a write carries for [certificate]. */
        fun rcertTag(certificate: ScopedCertificate): Array<String> = arrayOf(RCERT, certificate.signature.lowercase(), certificate.rights.toWire())

        /** A canonical u64 decimal (no sign, no leading zero), or null. */
        internal fun u64Decimal(s: String): ULong? {
            if (s.isEmpty() || !s.all { it in '0'..'9' } || (s.length > 1 && s[0] == '0')) return null
            return s.toULongOrNull()
        }

        /** The `wepoch` tag name: the writer epoch a rumor served at a writer address commits (CORD-03 §3). */
        const val WEPOCH = "wepoch"

        /** The `wcert` tag name: a writer post's certificate (CORD-03 §1). */
        const val WCERT = "wcert"

        /**
         * The writer epoch [rumor] commits, `NOT_PRESENT` when it carries no `wepoch`, or `MALFORMED`
         * when it carries one twice or not in canonical decimal (dropped wherever it arrives).
         */
        fun wepochOf(rumor: Event): Long {
            var found: Long = NOT_PRESENT
            for (t in rumor.tags) {
                if (t.isEmpty() || t[0] != WEPOCH) continue
                if (found != NOT_PRESENT) return MALFORMED
                val v = t.getOrNull(1)?.let { s -> if (s.isNotEmpty() && (s.length == 1 || s[0] != '0') && s.all { it in '0'..'9' }) s.toLongOrNull() else null }
                found = v ?: return MALFORMED
            }
            return found
        }

        const val NOT_PRESENT = -1L
        const val MALFORMED = -2L

        /** A post's certificate: its first `wcert` tag, a malformed one counting as none. */
        fun wcertOf(rumor: Event): String? =
            rumor.tags
                .firstOrNull { it.isNotEmpty() && it[0] == WCERT }
                ?.getOrNull(1)
                ?.takeIf { it.length == 128 && it.hexToByteArrayOrNull() != null }
    }
}
