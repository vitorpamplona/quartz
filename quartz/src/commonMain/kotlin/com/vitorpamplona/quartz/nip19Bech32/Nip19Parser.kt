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
package com.vitorpamplona.quartz.nip19Bech32

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip19Bech32.bech32.Bech32
import com.vitorpamplona.quartz.nip19Bech32.entities.Entity
import com.vitorpamplona.quartz.nip19Bech32.entities.NAddress
import com.vitorpamplona.quartz.nip19Bech32.entities.NEmbed
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.entities.NPub
import com.vitorpamplona.quartz.nip19Bech32.entities.NRelay
import com.vitorpamplona.quartz.nip19Bech32.entities.NSec
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.Log
import kotlinx.coroutines.CancellationException

object Nip19Parser {
    private val nip19PlusNip46regex: Regex =
        Regex(
            "(nostr:)?@?((nsec1|npub1|note1)([qpzry9x8gf2tvdw0s3jn54khce6mua7l]{58})|(nevent1|naddr1|nprofile1|nrelay1|nembed1|ncryptsec1)([qpzry9x8gf2tvdw0s3jn54khce6mua7l]+))([\\S]*)",
            RegexOption.IGNORE_CASE,
        )

    val nip19regex: Regex =
        Regex(
            "(nostr:)?@?((nsec1|npub1|note1)([qpzry9x8gf2tvdw0s3jn54khce6mua7l]{58})|(nevent1|naddr1|nprofile1|nrelay1|nembed1)([qpzry9x8gf2tvdw0s3jn54khce6mua7l]+))([\\S]*)",
            RegexOption.IGNORE_CASE,
        )

    val nip19regexEvents: Regex =
        Regex(
            "(nostr:)?@?(nevent1|naddr1|note1|nrelay1|nembed1)([qpzry9x8gf2tvdw0s3jn54khce6mua7l]+)([\\S]*)",
            RegexOption.IGNORE_CASE,
        )

    @Immutable
    data class ParseReturn(
        val entity: Entity,
        val nip19raw: String,
        val additionalChars: String? = null,
    )

    fun tryParseAndClean(uri: String?): String? {
        if (uri == null) return null

        try {
            val matcher = nip19PlusNip46regex.find(uri)
            if (matcher == null) {
                return null
            }

            val type = matcher.groups[3]?.value ?: matcher.groups[5]?.value // npub1
            val key = matcher.groups[4]?.value ?: matcher.groups[6]?.value // bech32

            return type!! + key
        } catch (e: Throwable) {
            Log.d("NIP19 Parser") { "Issue trying to Decode NIP19 $uri: ${e.message}" }
        }

        return null
    }

    fun uriToRoute(uri: String?): ParseReturn? {
        if (uri == null) return null

        try {
            val matcher = nip19PlusNip46regex.find(uri) ?: return null

            val type = matcher.groups[3]?.value ?: matcher.groups[5]?.value // npub1
            val key = matcher.groups[4]?.value ?: matcher.groups[6]?.value // bech32
            val additionalChars = matcher.groups[7]?.value // additional chars

            if (type == null) return null

            return parseComponents(type, key, additionalChars?.ifEmpty { null })
        } catch (e: Throwable) {
            Log.d("NIP19 Parser") { "Issue trying to Decode NIP19 $uri: ${e.message}" }
        }

        return null
    }

    /**
     * Decodes `type + key` (`type` is the prefix with its `1`, in either case) to its entity, or
     * null when it is not one, without throwing: [Bech32.decodeBytesOrNull] also checks that the
     * hrp is [type]'s. The content scans ([parseAll] and friends) skip the concatenation and decode
     * each candidate in place.
     */
    fun parseComponents(
        type: String,
        key: String?,
        additionalChars: String?,
    ): ParseReturn? =
        (type + key).let { nip19 ->
            entityAt(type.lowercase(), nip19, 0, nip19.length)?.let { ParseReturn(it, nip19, additionalChars) }
        }

    /**
     * How many `nembed1…` a single content decodes. Each is a gunzip of up to
     * [NEmbed.MAX_INFLATED_BYTES] and a JSON parse, run on ingest for every note that cites one,
     * per relay copy: unbounded, one note of a few hundred embeds cost a few hundred of those.
     */
    const val MAX_NEMBEDS_PER_CONTENT = 8

    /** The longest `nembed1…` (in chars) worth decoding: past this its gzip alone exceeds what we inflate. */
    const val MAX_NEMBED_CHARS = 256 * 1024

    /**
     * [entityAt] into [out], skipping an nembed past [MAX_NEMBED_CHARS] or once [inflates] (this
     * content's count of nembeds handed to the gunzip, one slot) reaches [MAX_NEMBEDS_PER_CONTENT].
     * Every attempt counts, not only those that produced an event: a refused bomb or a body that is
     * not JSON costs the same gunzip as a good one.
     */
    private fun addEntityAt(
        out: ArrayList<Entity>,
        inflates: IntArray,
        lowerType: String,
        s: String,
        start: Int,
        end: Int,
    ) {
        if (lowerType == "nembed1") {
            if (end - start > MAX_NEMBED_CHARS || inflates[0] >= MAX_NEMBEDS_PER_CONTENT) return
            // A candidate whose checksum fails never reaches the gunzip, so it costs no attempt.
            val bytes = Bech32.decodeBytesOrNull(s, "nembed", start, end) ?: return
            inflates[0]++
            nembedOf(bytes, s, start, end)?.let { out.add(it) }
            return
        }
        entityAt(lowerType, s, start, end)?.let { out.add(it) }
    }

    private fun nembedOf(
        bytes: ByteArray,
        s: String,
        start: Int,
        end: Int,
    ): NEmbed? =
        try {
            NEmbed.parse(bytes)
        } catch (e: Throwable) {
            // an nembed's gzip or JSON
            Log.d("NIP19 Parser") { "Issue trying to Decode NIP19 ${s.substring(start, end)}: ${e.message}" }
            null
        }

    /**
     * The entity spelled by `s[start, end)`, whose prefix is [lowerType] (lowercase, with its `1`),
     * or null. Decodes in place, so the content scan allocates nothing for a candidate that turns out
     * not to be an entity.
     */
    private fun entityAt(
        lowerType: String,
        s: String,
        start: Int,
        end: Int,
    ): Entity? =
        try {
            when (lowerType) {
                "nsec1" -> Bech32.decodeBytesOrNull(s, "nsec", start, end)?.let { NSec.parse(it) }
                "npub1" -> Bech32.decodeBytesOrNull(s, "npub", start, end)?.let { NPub.parse(it) }
                "note1" -> Bech32.decodeBytesOrNull(s, "note", start, end)?.let { NNote.parse(it) }
                "nprofile1" -> Bech32.decodeBytesOrNull(s, "nprofile", start, end)?.let { NProfile.parse(it) }
                "nevent1" -> Bech32.decodeBytesOrNull(s, "nevent", start, end)?.let { NEvent.parse(it) }
                "nrelay1" -> Bech32.decodeBytesOrNull(s, "nrelay", start, end)?.let { NRelay.parse(it) }
                "naddr1" -> Bech32.decodeBytesOrNull(s, "naddr", start, end)?.let { NAddress.parse(it) }
                "nembed1" -> Bech32.decodeBytesOrNull(s, "nembed", start, end)?.let { NEmbed.parse(it) }
                else -> null
            }
        } catch (e: Throwable) {
            // the entity parsers can still throw (an nembed's gzip or JSON)
            Log.d("NIP19 Parser") { "Issue trying to Decode NIP19 ${s.substring(start, end)}: ${e.message}" }
            null
        }

    fun hasAny(content: String): Boolean = nip19regex.matches(content)

    // ---------------------------------------------------------------------------------------
    // ICU-free scanner for the ingest hot path.
    //
    // `java.util.regex` on Android is backed by ICU, and `Matcher.region()` -> `reset()` ->
    // `MatcherNative.setInput()` copies the ENTIRE input into native memory on every call.
    // `Regex.matchAt` builds a fresh Matcher per call, and [forEachNip19Match] calls it once per
    // candidate position — so scanning one note allocated a full native UTF-16 copy of its content
    // *per candidate*, with content running to 767KB in the tail. Because the Java Matcher object
    // is tiny, Java-heap-driven GC had no reason to reclaim them promptly, so the native heap grew
    // unbounded: measured 45MB -> 1372MB over a cold start, ending in an lmkd kill at ~1.9GB RSS.
    // Disabling this one scan made the native heap plateau at ~257MB instead.
    //
    // The grammar is small enough to match directly, so nothing here touches ICU. Case folding is
    // done ASCII-only on purpose: `RegexOption.IGNORE_CASE` maps to `Pattern.CASE_INSENSITIVE`,
    // which is ASCII-only unless `UNICODE_CASE` is also set. Using Kotlin's `ignoreCase = true`
    // would be Unicode-aware and would accept inputs the regex rejected (U+212A KELVIN SIGN folding
    // to `k`, say).
    // ---------------------------------------------------------------------------------------

    /** Entities whose bech32 payload the regexes pin to exactly 58 chars. */
    private val FIXED_58_PREFIXES = arrayOf("nsec1", "npub1", "note1")

    /** Entities whose bech32 payload is `+` (one or more). */
    private val VARIABLE_PREFIXES = arrayOf("nevent1", "naddr1", "nprofile1", "nrelay1", "nembed1")

    /** [nip19regexEvents] has no fixed-58 branch — there `note1` takes a variable payload. */
    private val EVENT_FIXED_58_PREFIXES = emptyArray<String>()

    private val EVENT_VARIABLE_PREFIXES = arrayOf("nevent1", "naddr1", "note1", "nrelay1", "nembed1")

    /**
     * `\S` in the trailing group. Java's `\s` is the six ASCII whitespace chars unless
     * `UNICODE_CHARACTER_CLASS` is set, so U+00A0 and friends count as NON-space here.
     */
    private fun isRegexSpace(c: Char): Boolean = c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r'

    /** ASCII-only case-insensitive prefix compare; [prefix] must be lowercase ASCII. */
    private fun matchesPrefixAt(
        content: String,
        offset: Int,
        prefix: String,
    ): Boolean {
        if (offset + prefix.length > content.length) return false
        for (k in prefix.indices) {
            val c = content[offset + k]
            val folded = if (c in 'A'..'Z') c + 32 else c
            if (folded != prefix[k]) return false
        }
        return true
    }

    /** End (exclusive) of the `[\S]*` run starting at [from]. */
    private fun endOfTrailing(
        content: String,
        from: Int,
    ): Int {
        var j = from
        while (j < content.length && !isRegexSpace(content[j])) j++
        return j
    }

    /**
     * True when one of the NIP-19 entity prefixes starts at [i].
     *
     * Every prefix begins with `n`, and English prose is ~7% `n`, so testing all
     * eight prefixes at each `n` is the bulk of the scan's cost. Dispatching on the
     * second character first narrows it to at most two candidates — most `n`s are
     * rejected by a single char compare.
     */
    private fun isCandidateAt(
        content: String,
        i: Int,
    ): Boolean {
        val c = content[i]
        if (c != 'n' && c != 'N') return false
        if (i + 1 >= content.length) return false
        return when (content[i + 1]) {
            'p', 'P' -> {
                content.regionMatches(i, "npub1", 0, 5, ignoreCase = true) ||
                    content.regionMatches(i, "nprofile1", 0, 9, ignoreCase = true)
            }

            's', 'S' -> {
                content.regionMatches(i, "nsec1", 0, 5, ignoreCase = true)
            }

            'o', 'O' -> {
                content.regionMatches(i, "note1", 0, 5, ignoreCase = true)
            }

            'e', 'E' -> {
                content.regionMatches(i, "nevent1", 0, 7, ignoreCase = true) ||
                    content.regionMatches(i, "nembed1", 0, 7, ignoreCase = true)
            }

            'a', 'A' -> {
                content.regionMatches(i, "naddr1", 0, 6, ignoreCase = true)
            }

            'r', 'R' -> {
                content.regionMatches(i, "nrelay1", 0, 7, ignoreCase = true)
            }

            'c', 'C' -> {
                content.regionMatches(i, "ncryptsec1", 0, 10, ignoreCase = true)
            }

            else -> {
                false
            }
        }
    }

    /**
     * Matches `<prefix><bech32 payload><[\S]*>` at every NIP-19 candidate position in [content],
     * without ICU — see the block comment above [FIXED_58_PREFIXES] for why that matters.
     *
     * [isCandidateAt] covers the union of the prefixes across the three NIP-19 regexes, so a
     * caller passing a narrower prefix set simply finds no match at a prefix it does not accept.
     *
     * The prefixes are mutually exclusive (none is a prefix of another), so the first one that
     * matches decides the branch, exactly as the regex alternation did. A fixed-58 entity with
     * fewer than 58 payload chars fails outright rather than falling through to the variable
     * branch, again matching the regex: no variable prefix can equal a fixed-58 one.
     */
    private inline fun forEachNip19Match(
        content: String,
        fixed58Prefixes: Array<String>,
        variablePrefixes: Array<String>,
        standaloneOnly: Boolean = false,
        action: (prefix: String, start: Int, dataEnd: Int, end: Int) -> Unit,
    ) {
        var i = 0
        val len = content.length
        // Jump between 'n'/'N' with indexOf — an intrinsified, vectorised char search — instead of
        // testing every character. Both cases are tracked separately so each is only re-searched
        // once consumed, amortising to about one indexOf per candidate. Measured ~2x faster on
        // content with no entity at all, which is 94% of real notes (2588-note production sample),
        // and ~26% faster on the 767KB mention-heavy tail. Small mention-dense content (a ~700B
        // note with 2 mentions) is a few microseconds slower; that trade is deliberate.
        var nextLower = content.indexOf('n')
        var nextUpper = content.indexOf('N')
        while (i < len) {
            if (nextLower in 0..<i) nextLower = content.indexOf('n', i)
            if (nextUpper in 0..<i) nextUpper = content.indexOf('N', i)
            i =
                when {
                    nextLower < 0 && nextUpper < 0 -> return
                    nextLower < 0 -> nextUpper
                    nextUpper < 0 -> nextLower
                    else -> if (nextLower < nextUpper) nextLower else nextUpper
                }
            if (i >= len) return
            if (isCandidateAt(content, i) && !(standaloneOnly && isEmbeddedAt(content, i))) {
                var end = -1

                for (prefix in fixed58Prefixes) {
                    if (!matchesPrefixAt(content, i, prefix)) continue
                    val dataStart = i + prefix.length
                    val dataEnd = dataStart + 58
                    if (dataEnd <= len && allBech32(content, dataStart, dataEnd)) {
                        end = endOfTrailing(content, dataEnd)
                        action(prefix, i, dataEnd, end)
                    }
                    break
                }

                if (end < 0) {
                    for (prefix in variablePrefixes) {
                        if (!matchesPrefixAt(content, i, prefix)) continue
                        val dataStart = i + prefix.length
                        var dataEnd = dataStart
                        while (dataEnd < len && Bech32.isDataChar(content[dataEnd])) dataEnd++
                        // `+` needs at least one payload char.
                        if (dataEnd > dataStart) {
                            end = endOfTrailing(content, dataEnd)
                            action(prefix, i, dataEnd, end)
                        }
                        break
                    }
                }

                // `end` is exclusive and always past `i`, so the scan still advances.
                if (end >= 0) {
                    i = end
                    continue
                }
            }
            i++
        }
    }

    /**
     * True when the entity starting at [at] is glued to the word before it (`xnpub1…`, `a.npub1…`)
     * rather than standing on its own. `nostr:` and `@` prefixes are part of a reference, so they are
     * skipped; a `/` is not glue, so a path link like `njump.me/npub1…` still counts as cited.
     */
    private fun isEmbeddedAt(
        content: String,
        at: Int,
    ): Boolean {
        var j = at
        if (j > 0 && content[j - 1] == '@') j--
        if (j >= 6 && content.regionMatches(j - 6, "nostr:", 0, 6, ignoreCase = true)) j -= 6
        if (j == 0) return false
        val c = content[j - 1]
        return c.isLetterOrDigit() || c == '.' || c == '-' || c == '_'
    }

    /**
     * The entity ending at [dataEnd] is a domain label — `npub1….blossom.band` — so it names a host,
     * not a person. [end] is the end of the trailing non-space run after it.
     */
    private fun isDomainLabelAt(
        content: String,
        dataEnd: Int,
        end: Int,
    ): Boolean = end - dataEnd > 1 && content[dataEnd] == '.' && content[dataEnd + 1].isLetterOrDigit()

    private fun allBech32(
        content: String,
        from: Int,
        to: Int,
    ): Boolean {
        for (k in from until to) {
            if (!Bech32.isDataChar(content[k])) return false
        }
        return true
    }

    /**
     * Scans [content] for NIP-19 entities.
     *
     * Walks to each candidate position with cheap char compares and applies
     * [nip19regex] **anchored** there, instead of letting `findAll` drive the
     * regex engine from every position in the string. `(nostr:)?@?` are optional,
     * so anchoring at the entity's own `n` matches the same entities and captures
     * the same type/key/trailing groups this function reads.
     *
     * Measured 9–23x faster across the production content distribution (median
     * 529 B, tail to 767 KB): ~19 MB/s -> 170–445 MB/s. Equivalence and speed are
     * guarded by `RegexContentBenchmark` in `commons`. Motivation: on an SM-T220
     * heap dump, 2,541 of 4,573 live Matchers were running this regex.
     */
    fun parseAll(content: String): List<Entity> {
        // Callers cache the result and most content cites nothing, so an empty result is the
        // shared emptyList(). The list is a val on purpose: creating it lazily, from a `var`
        // assigned inside the inlined scan lambda, came back empty on Kotlin/Native (linuxX64)
        // while working on the JVM.
        val returningList = ArrayList<Entity>()
        val inflates = IntArray(1)
        forEachNip19Match(content, FIXED_58_PREFIXES, VARIABLE_PREFIXES) { prefix, start, dataEnd, _ ->
            addEntityAt(returningList, inflates, prefix, content, start, dataEnd)
        }
        return returningList.ifEmpty { emptyList() }
    }

    /**
     * Like [parseAll], but only references that stand on their own: an entity glued to the text
     * before it (an `npub1…` subdomain of a Blossom URL, say) is not something the author cited, so
     * tagging it would `p`-tag (and notify) whoever's key happens to be in a link.
     */
    fun parseAllStandalone(content: String): List<Entity> {
        val returningList = ArrayList<Entity>()
        val inflates = IntArray(1)
        forEachNip19Match(content, FIXED_58_PREFIXES, VARIABLE_PREFIXES, standaloneOnly = true) { prefix, start, dataEnd, end ->
            if (!isDomainLabelAt(content, dataEnd, end)) {
                addEntityAt(returningList, inflates, prefix, content, start, dataEnd)
            }
        }
        return returningList.ifEmpty { emptyList() }
    }

    /** Same scan as [parseAll], restricted to the event-ish entities. */
    fun parseAllEvents(content: String): List<Entity> {
        val returningList = ArrayList<Entity>()
        val inflates = IntArray(1)
        forEachNip19Match(content, EVENT_FIXED_58_PREFIXES, EVENT_VARIABLE_PREFIXES) { prefix, start, dataEnd, _ ->
            addEntityAt(returningList, inflates, prefix, content, start, dataEnd)
        }
        return returningList.ifEmpty { emptyList() }
    }
}

fun decodePublicKey(key: String): ByteArray =
    when (val parsed = Nip19Parser.uriToRoute(key)?.entity) {
        is NSec -> parsed.toPubKey()

        is NPub -> parsed.hex.hexToByteArray()

        is NProfile -> parsed.hex.hexToByteArray()

        // Hex must be hex: Hex.decode reads a non-hex char as -1, so a typo was a different key.
        else -> if (Hex.isHex(key)) Hex.decode(key) else throw IllegalArgumentException("Not a public key: $key")
    }

fun decodePrivateKeyAsHexOrNull(key: String): HexKey? =
    try {
        when (val parsed = Nip19Parser.uriToRoute(key)?.entity) {
            is NSec -> parsed.hex

            is NPub -> null

            is NProfile -> null

            is NNote -> null

            is NEvent -> null

            is NEmbed -> null

            is NRelay -> null

            is NAddress -> null

            // 32 bytes of hex or nothing: a non-hex char (O for 0) used to decode as 0xF.
            else -> Hex.decode64OrNull(key)?.toHexKey()
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

/**
 * LENIENT: the pubkey [key] names, in any form, for code that holds a user's own input and wants
 * "whatever key this is": an npub, an nprofile, a `nostr:` URI of either, any even-length hex
 * (not checked to be 32 bytes), and also an **nsec**, which is decoded to the pubkey it controls.
 * Null for other entities and malformed input.
 *
 * That last case is a footgun wherever the input is meant to be PUBLIC (a config value, an
 * allow-list, a form field others see): a pasted nsec is accepted and the private key now sits
 * in a public place. Use [decodePublicKeyOnlyAsHexOrNull] there.
 */
fun decodePublicKeyAsHexOrNull(key: String): HexKey? =
    try {
        when (val parsed = Nip19Parser.uriToRoute(key)?.entity) {
            is NSec -> parsed.toPubKeyHex()
            is NPub -> parsed.hex
            is NProfile -> parsed.hex
            is NNote -> null
            is NEvent -> null
            is NEmbed -> null
            is NRelay -> null
            is NAddress -> null
            else -> if (Hex.isHex(key)) Hex.decode(key).toHexKey() else null
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

/**
 * STRICT: the pubkey [key] names when it is a PUBLIC key: an npub, an nprofile, a `nostr:` URI of
 * either, or exactly 64 hex characters (folded to lowercase). Never an nsec: unlike
 * [decodePublicKeyAsHexOrNull] it does not derive a pubkey from a private key, so a secret pasted
 * into a public setting is refused rather than silently accepted. Null for an nsec, any other
 * entity, hex that is not 32 bytes, a bad checksum and anything malformed.
 */
fun decodePublicKeyOnlyAsHexOrNull(key: String): HexKey? =
    try {
        when (val parsed = Nip19Parser.uriToRoute(key)?.entity) {
            is NPub -> parsed.hex.takeIf { it.length == 64 }
            is NProfile -> parsed.hex.takeIf { it.length == 64 }
            null -> key.takeIf { Hex.isHexKey(it) }?.lowercase()
            else -> null
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }

fun decodeEventIdAsHexOrNull(key: String): HexKey? =
    try {
        when (val parsed = Nip19Parser.uriToRoute(key)?.entity) {
            is NSec -> null
            is NPub -> null
            is NProfile -> null
            is NNote -> parsed.hex
            is NEvent -> parsed.hex
            is NAddress -> parsed.aTag()
            is NEmbed -> null
            is NRelay -> null
            else -> Hex.decode64OrNull(key)?.toHexKey()
        }
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        null
    }
