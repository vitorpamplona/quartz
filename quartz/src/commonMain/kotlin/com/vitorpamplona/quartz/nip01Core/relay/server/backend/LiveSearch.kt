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
import com.vitorpamplona.quartz.nip01Core.store.sqlite.FtsQuery
import com.vitorpamplona.quartz.nip50Search.SearchQuery
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.Log

/**
 * A NIP-50 `search` asked of one live event, as Quartz's SQLite store asks it of stored ones: the same
 * [FtsQuery] (STORE-S04), over the words FTS5 would index. A kind that is not [SearchableEvent] is
 * never found. Immutable, so any fan-out thread may ask it.
 *
 * Common code has no table to fold accents with (`cafe` finds `caf\u00E9`), so whether an accented
 * letter is another is a maybe, and a maybe lets the event through: a stray event costs a client less
 * than a missing one.
 */
internal class LiveSearch private constructor(
    /** Null when no event can answer the search. */
    private val query: Asked?,
) {
    /** [FtsQuery] with its texts split into words. */
    private sealed interface Asked {
        /** Consecutive words; [prefix] lets the last one be the start of a longer word. */
        class Run(
            val words: List<String>,
            val prefix: Boolean,
        ) : Asked

        class AllOf(
            val wanted: List<Asked>,
            val unwanted: List<Asked>,
        ) : Asked

        class AnyOf(
            val options: List<Asked>,
        ) : Asked
    }

    /** [words] is the event's text from [wordsOf], null for a kind no search finds. */
    fun matches(words: List<String>?): Boolean = words != null && query != null && holds(query, words, certain = false)

    /** Whether [words] may answer [asked], or, when [certain], whether they do for sure. */
    private fun holds(
        asked: Asked,
        words: List<String>,
        certain: Boolean,
    ): Boolean =
        when (asked) {
            is Asked.Run -> holdsRun(asked, words, certain)

            is Asked.AnyOf -> asked.options.any { holds(it, words, certain) }

            // Only what is excluded for sure rules an event out that may answer.
            is Asked.AllOf -> asked.wanted.all { holds(it, words, certain) } && asked.unwanted.none { holds(it, words, !certain) }
        }

    private fun holdsRun(
        run: Asked.Run,
        words: List<String>,
        certain: Boolean,
    ): Boolean {
        for (start in 0..words.size - run.words.size) {
            var k = 0
            while (k < run.words.size && sameWord(words[start + k], run.words[k], run.prefix && k == run.words.lastIndex, certain)) k++
            if (k == run.words.size) return true
        }
        return false
    }

    companion object {
        /** The search as something to ask, or null when it constrains nothing. */
        fun of(search: String?): LiveSearch? {
            val text = SearchQuery.stripExtensions(search)
            return if (text.isNullOrBlank()) null else LiveSearch(FtsQuery.parse(text)?.let(::asked))
        }

        private fun asked(query: FtsQuery): Asked =
            when (query) {
                is FtsQuery.Words -> Asked.Run(split(query.text), query.prefix)
                is FtsQuery.AllOf -> Asked.AllOf(query.wanted.map(::asked), query.unwanted.map(::asked))
                is FtsQuery.AnyOf -> Asked.AnyOf(query.options.map(::asked))
            }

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

        private fun split(text: String): List<String> {
            val out = ArrayList<String>()
            var i = 0
            while (i < text.length) {
                val start = i
                while (i < text.length && isInWord(text, i)) i++
                if (i > start) out.add(text.substring(start, i).lowercase().replace(FINAL_SIGMA, SIGMA)) else i++
            }
            return out
        }

        /** An accent written as its own char belongs to the letter before it, as a low surrogate does to its high one. */
        private fun isInWord(
            text: String,
            i: Int,
        ): Boolean {
            val at = if (i > 0 && text[i].isLowSurrogate() && text[i - 1].isHighSurrogate()) i - 1 else i
            return FtsQuery.isIndexed(text, at) || isAccent(text[at])
        }

        // One letter to the store, whichever a word is written with; lowercasing picks by position.
        private const val FINAL_SIGMA = '\u03C2'
        private const val SIGMA = '\u03C3'

        private fun isAccent(c: Char) = c in '\u0300'..'\u036F'

        private fun sameWord(
            word: String,
            asked: String,
            prefix: Boolean,
            certain: Boolean,
        ): Boolean {
            if (certain) return if (prefix) word.startsWith(asked) else word == asked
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
