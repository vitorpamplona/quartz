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
package com.vitorpamplona.quartz.nip01Core.store.sqlite

/**
 * A NIP-50 `search`, as typed by a person, read into what it asks for (STORE-S04). Every string is a
 * search: raw, FTS5 reads most punctuation as syntax, and `it's`, `foo-bar`, `#bitcoin` or
 * `vitor.com` failed the whole REQ.
 *
 *  - Words are ANDed. One with punctuation matches as its parts in a row.
 *  - `"a phrase"`, `prefix*`, `"a phrase"*`, `AND`, `OR` and parentheses. An operator with nothing to
 *    join is a word, an open parenthesis closes at the end.
 *  - `-` and `NOT` exclude the word, phrase or group after them, within the group they are in.
 *  - A word with nothing an index holds (`!`, `⚡`) is no condition.
 */
internal sealed interface FtsQuery {
    /** A word or phrase, [prefix] when it may go on. */
    class Words(
        val text: String,
        val prefix: Boolean,
    ) : FtsQuery

    /** Every one of [wanted], which is never empty, and none of [unwanted]. */
    class AllOf(
        val wanted: List<FtsQuery>,
        val unwanted: List<FtsQuery>,
    ) : FtsQuery

    class AnyOf(
        val options: List<FtsQuery>,
    ) : FtsQuery

    companion object {
        /**
         * Whether FTS5's `unicode61` makes the character at [i] of [text] part of a word: letters, any
         * kind of number, private use. Of a character past 16 bits only its first half answers.
         */
        fun isIndexed(
            text: String,
            i: Int,
        ): Boolean {
            val c = text[i]
            return when {
                // Past 16 bits there are letters (𝓈, 𠀀) and emoji, which start at U+1F000 or are tags at U+E0000.
                c.isHighSurrogate() -> text.getOrNull(i + 1)?.isLowSurrogate() == true && c !in '\uD83C'..'\uD83E' && c != '\uDB40'

                c.isLowSurrogate() -> false

                else -> c.isLetterOrDigit() || c.category == CharCategory.LETTER_NUMBER || c.category == CharCategory.OTHER_NUMBER || c.category == CharCategory.PRIVATE_USE
            }
        }

        /** An expression that matches no event. */
        private const val NOTHING = "\"\""

        private val OPERATORS = setOf("AND", "OR", "NOT", "NEAR")

        /** What [search] asks for, or null when no event can answer it: nothing to find, or past the limits of [FtsQueryParser]. */
        fun parse(search: String): FtsQuery? = FtsQueryParser(search).parse()

        /** [search] as an FTS5 `MATCH` expression, which always parses. */
        fun of(search: String): String = parse(search)?.toMatch() ?: NOTHING

        private fun FtsQuery.toMatch(): String =
            when (this) {
                is Words -> {
                    quote(text) + if (prefix) "*" else ""
                }

                is AnyOf -> {
                    options.joinToString(" OR ") { it.toMatch() }
                }

                is AllOf -> {
                    // Unwritten between words, where FTS5 forgives one its tokenizer leaves nothing of.
                    val words = wanted.filterIsInstance<Words>().joinToString(" ") { it.toMatch() }
                    val groups = wanted.filter { it !is Words }.map { "(${it.toMatch()})" }
                    val all = (listOf(words).filter { it.isNotEmpty() } + groups).joinToString(" AND ")
                    if (unwanted.isEmpty()) all else "($all) NOT (${unwanted.joinToString(" OR ") { it.toMatch() }})"
                }
            }

        /**
         * FTS5 reads the expression as a C string, so a NUL would end it early; and half an emoji
         * would take the closing quote with it when SQLite turns the text into UTF-8.
         */
        private fun quote(text: String): String {
            if (text.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } && text !in OPERATORS) return text
            val out = StringBuilder(text.length + 2).append('"')
            text.forEachIndexed { i, c ->
                val whole =
                    when {
                        c.isHighSurrogate() -> text.getOrNull(i + 1)?.isLowSurrogate() == true
                        c.isLowSurrogate() -> text.getOrNull(i - 1)?.isHighSurrogate() == true
                        else -> c != '\u0000'
                    }
                out.append(if (whole) c else ' ')
            }
            return out.append('"').toString()
        }
    }
}

/**
 * Reads one search. It gives up (the search finds nothing) rather than drop a part, which would
 * answer, or delete, more than was asked for:
 *
 *  - past [MAX_TERMS] different words: each costs a walk of its postings and a share of the ranking
 *    of every hit, so a few KB of common words held a connection for seconds;
 *  - past [MAX_PREFIXES] prefixes, each of which is every word that starts so;
 *  - past [MAX_DEPTH] groups in one another: FTS5's own parser overflows a little further on;
 *  - for an exclusion of nothing but exclusions, `-(-word)`.
 */
private class FtsQueryParser(
    search: String,
) {
    private enum class Type { WORDS, AND, OR, NOT, MINUS, OPEN, CLOSE }

    /** [words] is null for a word no index holds. An operator has it too, for when it turns out to be a word. */
    private class Token(
        val type: Type,
        val words: FtsQuery.Words? = null,
    )

    private class Run {
        val wanted = LinkedHashMap<String, FtsQuery>()
        val unwanted = LinkedHashMap<String, FtsQuery>()

        fun onlyExcludes() = wanted.isEmpty() && unwanted.isNotEmpty()

        fun toQuery(): FtsQuery? =
            when {
                wanted.isEmpty() -> null
                wanted.size == 1 && unwanted.isEmpty() -> wanted.values.first()
                else -> FtsQuery.AllOf(wanted.values.toList(), unwanted.values.toList())
            }
    }

    private class TooMuchException : Exception()

    private val tokens = ArrayList<Token>()
    private var at = 0
    private val terms = HashSet<String>()
    private val prefixes = HashSet<String>()

    /** How many exclusions the reader is inside of. */
    private var excluding = 0

    init {
        read(search)
    }

    fun parse(): FtsQuery? =
        try {
            alternatives(0).toQuery()
        } catch (_: TooMuchException) {
            null
        }

    // ---- grammar: alternatives = run (OR run)*, run = (AND? (- | NOT)? (words | group))* ----

    private fun alternatives(depth: Int): Run {
        if (depth > MAX_DEPTH) throw TooMuchException()
        val runs = ArrayList<Run>()
        do {
            runs.add(run(depth))
            val more = tokens.getOrNull(at)?.type == Type.OR
            if (more) at++
        } while (more)
        if (runs.size == 1) return runs[0]

        // "a OR -b" would be nearly every event: an index can't list what it doesn't hold.
        val options = LinkedHashMap<String, FtsQuery>()
        runs.forEach { run ->
            // Dropped, it answers less. Within an exclusion that is more: `-(a OR -b)` wants b.
            if (excluding > 0 && run.onlyExcludes()) throw TooMuchException()
            when (val query = run.toQuery()) {
                null -> {}

                is FtsQuery.AnyOf -> {
                    query.options.forEach { options[key(it)] = it }
                }

                else -> {
                    options[key(query)] = query
                }
            }
        }
        val all = Run()
        if (options.size == 1) {
            all.want(options.values.first())
        } else if (options.isNotEmpty()) {
            all.want(FtsQuery.AnyOf(options.values.toList()))
        }
        return all
    }

    private fun run(depth: Int): Run {
        val run = Run()
        var started = false
        while (at < tokens.size) {
            val token = tokens[at]
            // An operator needs something on both sides to be one.
            val joins = started && startsOperand(at + 1)
            when (token.type) {
                Type.OR if joins -> {
                    return run
                }

                Type.AND if joins -> {
                    at++
                    continue
                }

                Type.CLOSE -> {
                    if (depth > 0) return run
                    at++
                    continue
                }

                Type.OPEN -> {
                    val group = group(depth)
                    group.wanted.values.forEach { run.want(it) }
                    run.unwanted.putAll(group.unwanted)
                }

                Type.MINUS -> {
                    at++
                    exclude(run, depth)
                }

                Type.NOT if joins -> {
                    at++
                    if (tokens[at].type == Type.MINUS) at++
                    exclude(run, depth)
                }

                else -> {
                    token.words?.let { run.want(count(it)) }
                    at++
                }
            }
            started = true
        }
        return run
    }

    /** `a (b c)` is `a b c`. */
    private fun Run.want(query: FtsQuery) {
        if (query is FtsQuery.AllOf) {
            query.wanted.forEach { want(it) }
            query.unwanted.forEach { unwanted[key(it)] = it }
        } else {
            wanted[key(query)] = query
        }
    }

    private fun exclude(
        run: Run,
        depth: Int,
    ) {
        val token = tokens.getOrNull(at) ?: return
        val query =
            if (token.type == Type.OPEN) {
                excluding++
                val group = group(depth)
                excluding--
                if (group.onlyExcludes()) throw TooMuchException()
                group.toQuery()
            } else {
                at++
                token.words?.let { count(it) }
            }
        when (query) {
            null -> {}

            is FtsQuery.AnyOf -> {
                query.options.forEach { run.unwanted[key(it)] = it }
            }

            else -> {
                run.unwanted[key(query)] = query
            }
        }
    }

    private fun group(depth: Int): Run {
        at++
        val group = alternatives(depth + 1)
        if (tokens.getOrNull(at)?.type == Type.CLOSE) at++
        return group
    }

    private fun startsOperand(index: Int): Boolean =
        when (tokens.getOrNull(index)?.type) {
            Type.WORDS, Type.OPEN, Type.MINUS, Type.NOT -> true
            else -> false
        }

    private fun count(words: FtsQuery.Words): FtsQuery.Words {
        if (words.prefix) prefixes.add(words.text)
        terms.add(words.text)
        if (terms.size > MAX_TERMS || prefixes.size > MAX_PREFIXES) throw TooMuchException()
        return words
    }

    /** Tells a part from another, so one that is repeated is asked for once. */
    private fun key(query: FtsQuery): String =
        when (query) {
            is FtsQuery.Words -> "\"${query.text}\"${if (query.prefix) "*" else ""}"
            is FtsQuery.AnyOf -> query.options.joinToString("|", "(", ")") { key(it) }
            is FtsQuery.AllOf -> query.wanted.joinToString(" ", "(", "") { key(it) } + query.unwanted.joinToString(" ", "-(", "))") { key(it) }
        }

    // ---- tokens ----

    private fun read(search: String) {
        var i = 0
        while (i < search.length) {
            val c = search[i]
            when {
                isGap(c) -> {
                    i++
                }

                c == '(' || c == ')' -> {
                    tokens.add(Token(if (c == '(') Type.OPEN else Type.CLOSE))
                    i++
                }

                c == '"' -> {
                    val close = search.indexOf('"', i + 1)
                    val end = if (close < 0) search.length else close
                    val text = search.substring(i + 1, end)
                    i = minOf(end + 1, search.length)
                    val prefix = search.getOrNull(i) == '*'
                    if (prefix) i++
                    tokens.add(Token(Type.WORDS, words(text, prefix)))
                }

                // Several dashes exclude like one; a dash with nothing after it is nothing.
                c == '-' -> {
                    while (search.getOrNull(i) == '-') i++
                    val next = search.getOrNull(i)
                    if (next != null && !isGap(next) && next != ')') tokens.add(Token(Type.MINUS))
                }

                else -> {
                    val start = i
                    while (i < search.length && !isGap(search[i]) && search[i] != '(' && search[i] != ')' && search[i] != '"') i++
                    val word = search.substring(start, i)
                    val type =
                        when (word) {
                            "AND" -> Type.AND
                            "OR" -> Type.OR
                            "NOT" -> Type.NOT
                            else -> Type.WORDS
                        }
                    tokens.add(Token(type, if (word.endsWith('*')) words(word.dropLast(1), true) else words(word, false)))
                }
            }
        }
    }

    private fun isGap(c: Char) = c.isWhitespace() || c == '\u0000'

    /** A single ASCII letter as a prefix is a good part of the index: it stays a word. */
    private fun words(
        text: String,
        prefix: Boolean,
    ): FtsQuery.Words? = if (hasIndexed(text)) FtsQuery.Words(text, prefix && (text.length > 1 || text[0].code > 127)) else null

    private fun hasIndexed(text: String): Boolean = text.indices.any { FtsQuery.isIndexed(text, it) }

    private companion object {
        const val MAX_TERMS = 128
        const val MAX_PREFIXES = 16
        const val MAX_DEPTH = 8
    }
}
