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
package com.vitorpamplona.quartz.nip10Notes.content

import com.vitorpamplona.quartz.utils.urldetector.detection.UrlDetector

/** Curly quotes and guillemets: they wrap a hashtag or follow it (`#nostr\u2019s`), and are never part of it. */
private const val CURLY_QUOTES = "\u00AB\u00BB\u2039\u203A\u2018\u2019\u201A\u201C\u201D\u201E"

/**
 * A hashtag that opens a word. [findHashtags] also reads the ones behind punctuation, another
 * hashtag or a link. `\s` is spelled out because on Kotlin/JS it also matches Unicode spaces, which
 * the JVM's does not.
 */
val hashtagSearch = Regex("(?:[ \\t\\n\\x0B\\f\\r]|^)#([^ \\t\\n\\x0B\\f\\r!@#\$%^&*()=+./,\\[\\{\\]\\};:'\"?><$CURLY_QUOTES]+)")

/**
 * Characters that end a hashtag: the punctuation class spelled out in [hashtagSearch], plus ASCII
 * whitespace. Besides [CURLY_QUOTES], every non-ASCII character continues the tag, so accented
 * letters, CJK and emoji are all valid tag content.
 */
private val HASHTAG_TERMINATORS =
    BooleanArray(128).apply {
        for (c in 0x09..0x0D) this[c] = true
        this[' '.code] = true
        for (c in "!@#\u0024%^&*()=+./,[{]};:'\"?><") this[c.code] = true
    }

/** True while [c] can still be part of a hashtag. */
private fun isHashtagChar(c: Char): Boolean = if (c.code < 128) !HASHTAG_TERMINATORS[c.code] else c !in CURLY_QUOTES

/**
 * Punctuation that may stand between a hashtag and what comes before it. `&` is not in it: `&#39;`
 * is an HTML entity.
 */
private fun isHashtagOpener(c: Char): Boolean = c in "([{<>}]),.;:/|!?'\"" || c in CURLY_QUOTES

/**
 * Where the links of one word end, to tell `nos.lol,#nostr` from `word,#nostr`. A word is searched
 * once however many `#` it holds, so a long one costs no more than its length.
 */
private class LinkEnds(
    private val content: String,
) {
    private var wordEnd = 0
    private var ends: Set<Int> = emptySet()

    fun contains(index: Int): Boolean {
        if (index >= wordEnd) readWordAt(index)
        return index in ends
    }

    private fun readWordAt(index: Int) {
        var start = index
        while (start > wordEnd && !isAsciiRegexSpace(content[start - 1])) start--
        var end = index
        while (end < content.length && !isAsciiRegexSpace(content[end])) end++
        wordEnd = end

        val word = content.substring(start, end)
        // The detector needs a dot, a scheme's or port's colon, or a path's slash to see a link.
        ends = if (word.none { it == '.' || it == ':' || it == '/' }) emptySet() else linkEndsIn(word, start)
    }

    private fun linkEndsIn(
        word: String,
        offset: Int,
    ): Set<Int> {
        val found = HashSet<Int>()
        var from = 0
        UrlDetector(word).detect().forEach { url ->
            val at = word.indexOf(url.originalUrl, from)
            if (at >= 0) {
                from = at + url.originalUrl.length
                if (url.hasValidTopLevelDomain()) found.add(offset + from)
            }
        }
        return found
    }
}

/**
 * Collects the hashtags in [content].
 *
 * A hashtag opens a word (`#nostr`), alone or behind punctuation (`(#nostr)`), or follows another
 * hashtag (`#nostr,#bitcoin`, `#nostr#bitcoin`) or a link (`nos.lol,#nostr`). Glued to anything
 * else it is not one: `C#sharp`, `word,#nostr`, `&#39;`, or the fragment of a URL.
 *
 * Jumps between `#` occurrences with `indexOf` — an intrinsified char search — and then matches
 * `#<tag>` directly, character by character, rather than anchoring a regex there.
 *
 * **Why not a regex.** On Android `java.util.regex` is ICU-backed, and `Matcher.region()` ->
 * `reset()` -> `MatcherNative.setInput()` copies the *entire input* into native memory on every
 * call. `Regex.matchAt` builds a fresh Matcher per call, so anchoring one at each candidate cost a
 * full native UTF-16 copy of the note's content **per `#`** — the same defect that drove the app's
 * native heap to ~1.9GB on a cold start via the NIP-19 scanner. This one is worse: measured over
 * 2588 real notes it minted 43,626 Matchers copying 9.6GB in total, with a single 119KB note
 * costing 279MB, because a whitespace-preceded `#` is far more common in prose than a NIP-19
 * prefix. The Java `Matcher` object is tiny, so Java-heap-driven GC had no reason to reclaim them
 * promptly while each pinned native memory.
 *
 * The scan is tested against a regex of the same rule, not used here for that reason.
 */
fun findHashtags(
    content: String,
    output: MutableSet<String> = mutableSetOf(),
): List<String> {
    if (content.isBlank()) return emptyList()

    // Where the last hashtag read ends: the next one may follow it with no space.
    var lastEnd = 0
    var links: LinkEnds? = null

    var h = content.indexOf('#')
    while (h >= 0) {
        var end = h + 1
        while (end < content.length && isHashtagChar(content[end])) end++

        // A hashtag needs at least one character.
        if (end > h + 1) {
            var before = h
            // Stops at the last hashtag, whose own last character can be a `|`.
            while (before > lastEnd && isHashtagOpener(content[before - 1])) before--

            val opens =
                before == lastEnd || isAsciiRegexSpace(content[before - 1]) ||
                    (before < h && (links ?: LinkEnds(content).also { links = it }).contains(before))

            if (opens) {
                lastEnd = end
                val tag = content.substring(h + 1, end)
                // Non-ASCII whitespace (U+00A0 and friends) is valid tag content to the regex but
                // still blank to Kotlin, and the old code dropped those too.
                if (tag.isNotBlank()) output.add(tag)
            }
        }
        h = content.indexOf('#', end)
    }
    return output.toList()
}
