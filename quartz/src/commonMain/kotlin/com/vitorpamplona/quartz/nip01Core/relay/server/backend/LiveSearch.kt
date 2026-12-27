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
package com.vitorpamplona.quartz.nip01Core.relay.server.backend

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip50Search.SearchQuery
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.Log

/**
 * A NIP-50 `search` asked of one live event, read as Quartz's SQLite store reads it over stored ones
 * (STORE-S01, S04): whole words of the event's indexed text, case and Latin accents folded, every
 * term, phrase and `prefix*` required and every `-exclusion` absent, and a kind that is not
 * [SearchableEvent] never found. Where common code cannot tell what the store would answer, the
 * event is let through: a stray event costs a client less than a missing one. Immutable, so any
 * fan-out thread may ask it.
 */
internal class LiveSearch private constructor(
    private val required: List<Run>,
    private val excluded: List<Run>,
) {
    /** Words that must be consecutive; [prefix] lets the last one be the start of a longer word. */
    private class Run(
        val words: List<String>,
        val prefix: Boolean,
    )

    /** [words] is the event's text from [wordsOf], null for a kind no search finds. */
    fun matches(words: List<String>?): Boolean = words != null && required.all { holds(words, it, false) } && excluded.none { holds(words, it, true) }

    private fun holds(
        words: List<String>,
        run: Run,
        exact: Boolean,
    ): Boolean {
        for (start in 0..words.size - run.words.size) {
            var k = 0
            while (k < run.words.size && sameWord(words[start + k], run.words[k], run.prefix && k == run.words.lastIndex, exact)) k++
            if (k == run.words.size) return true
        }
        return false
    }

    companion object {
        /** The search as something to ask, or null when it constrains nothing or only FTS5 can say what it means. */
        fun of(search: String?): LiveSearch? {
            if (search.isNullOrBlank()) return null
            // Letters past U+FFFF are words to the store and emoji are not; common code cannot tell them apart.
            if (search.any(Char::isSurrogate)) return null
            // `word *`, `word*other` and `"a phrase"*` hold a prefix to FTS5 that the parser below misses.
            if (search.indices.any { search[it] == '*' && !endsAWord(search, it) } && search.any(::isWordChar)) return null
            // A NUL parts words to FTS5 and none to the parser below.
            if ('\u0000' in search) return null
            val query = SearchQuery.parse(search)
            val typed = query.terms.split(' ').filter { it.isNotEmpty() }
            val terms = typed.filter { it != "AND" }.ifEmpty { typed }
            // Alternatives and distances: an event is let through rather than lost to a guess.
            if (terms.any { it == "OR" || it == "NOT" || it.startsWith("NEAR(") }) return null
            // FTS5 starts a new term at a `^` or a quote inside one.
            val pieces = terms.flatMap { it.split('^', '"') }
            val required = pieces.map { Run(split(it), it.endsWith('*')) } + query.phrases.map { Run(split(it), false) }
            val excluded = (query.notTerms + query.notPhrases).map { Run(split(it), false) }
            if (required.isEmpty() && excluded.isEmpty()) return null
            // Text without a single word (an emoji) is not indexed, and exclusions alone find nothing.
            val asked = required.filter { it.words.isNotEmpty() }
            return LiveSearch(asked.ifEmpty { listOf(NEVER) }, excluded.filter { it.words.isNotEmpty() })
        }

        private fun endsAWord(
            search: String,
            star: Int,
        ): Boolean = star > 0 && isWordChar(search[star - 1]) && (star == search.lastIndex || search[star + 1].isWhitespace())

        /** The words the store indexes for [event], or null for a kind it does not index or a text that cannot be read. */
        fun wordsOf(event: Event): List<String>? {
            if (event !is SearchableEvent) return null
            return try {
                split(event.indexableContent())
            } catch (e: Exception) {
                Log.w("LiveSearch", "no text could be read from ${event.id}", e)
                null
            }
        }

        /** No indexed word is empty, so this one is never found. */
        private val NEVER = Run(listOf(""), false)

        private fun split(text: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < text.length) {
                while (i < text.length && !isWordChar(text[i])) i++
                val start = i
                while (i < text.length && isWordChar(text[i])) i++
                if (i > start) out.add(text.substring(start, i).lowercase().replace(FINAL_SIGMA, SIGMA))
            }
            return out
        }

        // One letter to the store, whichever a word is written with; lowercasing picks by position.
        private const val FINAL_SIGMA = '\u03C2'
        private const val SIGMA = '\u03C3'

        /** An accent written as its own char belongs to the letter before it. */
        private fun isWordChar(c: Char) = c.isLetterOrDigit() || isAccent(c) || c.category in OTHER_WORD_CATEGORIES

        /** Numbers that are not digits (`½`, `Ⅷ`) and private use chars, which FTS5 puts in words too. */
        private val OTHER_WORD_CATEGORIES = setOf(CharCategory.LETTER_NUMBER, CharCategory.OTHER_NUMBER, CharCategory.PRIVATE_USE)

        private fun isAccent(c: Char) = c in '\u0300'..'\u036F'

        private fun sameWord(
            word: String,
            asked: String,
            prefix: Boolean,
            exact: Boolean,
        ): Boolean {
            // An exclusion takes no accented letter for another: that would lose an event.
            if (exact) return word == asked
            var i = 0
            var j = 0
            while (true) {
                while (i < word.length && isAccent(word[i])) i++
                while (j < asked.length && isAccent(asked[j])) j++
                if (j == asked.length) return asked.isNotEmpty() && (prefix || i == word.length)
                if (i == word.length || !sameLetter(word[i], asked[j])) return false
                i++
                j++
            }
        }

        /**
         * The store folds accents (`cafe` finds `café`), and common code has no table to do it with:
         * an accented Latin letter is taken for any plain one, which can let a stray event through
         * and never loses one.
         */
        private fun sameLetter(
            a: Char,
            b: Char,
        ): Boolean = a == b || (isAccentedLatin(a) && (b in 'a'..'z' || isAccentedLatin(b))) || (isAccentedLatin(b) && a in 'a'..'z')

        private fun isAccentedLatin(c: Char) = c in '\u00DF'..'\u024F' || c in '\u1E00'..'\u1EFF'
    }
}
