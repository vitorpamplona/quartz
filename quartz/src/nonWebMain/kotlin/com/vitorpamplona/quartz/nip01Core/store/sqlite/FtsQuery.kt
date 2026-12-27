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
 * A NIP-50 `search`, as typed by a person, turned into an FTS5 `MATCH` expression that always
 * parses. FTS5 reads most punctuation as syntax: `it's`, `foo-bar`, `#bitcoin` and `vitor.com` each
 * failed the whole REQ with "syntax error" or "no such column".
 *
 *  - Words are ANDed. One with punctuation is quoted, so it matches as its parts in a row.
 *  - `"a phrase"`, `prefix*`, `"a phrase"*`, `AND`, `OR`, `NOT` and parentheses keep their meaning
 *    where they form an expression. Where they don't (`AND` alone, an open parenthesis) they are words.
 *  - `-word` and `-"a phrase"` exclude. Alone they match nothing: an index finds what is there.
 *  - A word with nothing the index holds (`!`, `⚡`) is no condition next to others, and matches
 *    nothing alone.
 */
internal class FtsQuery private constructor(
    private val tokens: List<Token>,
) {
    private enum class Type { OPERAND, OPERATOR, OPEN, CLOSE }

    /** [text] is what goes in the expression; [literal] the same as a plain word, when it can't be syntax. */
    private class Token(
        val type: Type,
        val text: String,
        val literal: String = text,
    )

    private var at = 0

    private fun type() = tokens.getOrNull(at)?.type

    /** `operand | (expression)`, joined by an operator, or by nothing: AND. Null when that isn't what the tokens are. */
    private fun expression(depth: Int): String? {
        if (depth > MAX_DEPTH) return null
        val out = StringBuilder()
        var afterGroup = false
        while (true) {
            val group = type() == Type.OPEN
            val part =
                if (group) {
                    at++
                    val inner = expression(depth + 1) ?: return null
                    if (type() != Type.CLOSE) return null
                    "($inner)"
                } else {
                    if (type() != Type.OPERAND) return null
                    tokens[at].text
                }
            at++
            // FTS5 takes an unwritten AND between words, where it binds tightest, but not next to a parenthesis.
            if (out.isNotEmpty() && out.last() != ' ') out.append(if (group || afterGroup) " AND " else " ")
            out.append(part)
            afterGroup = group
            when (type()) {
                null, Type.CLOSE -> {
                    return out.toString()
                }

                Type.OPERATOR -> {
                    out.append(' ').append(tokens[at++].text).append(' ')
                }

                else -> {}
            }
        }
    }

    private fun toMatch(): String = expression(0)?.takeIf { at == tokens.size } ?: tokens.joinToString(" ") { it.literal }

    companion object {
        private val KEYWORDS = setOf("AND", "OR", "NOT", "NEAR")

        private const val NOTHING = "\"\""

        /** Nested deeper, FTS5 gives up ("parser stack overflow"). */
        private const val MAX_DEPTH = 32

        fun of(search: String): String {
            val tokens = ArrayList<Token>()
            val excluded = ArrayList<String>()
            var i = 0
            while (i < search.length) {
                val c = search[i]
                when {
                    c.isWhitespace() || c == '\u0000' -> {
                        i++
                    }

                    c == '(' -> {
                        tokens.add(Token(Type.OPEN, "(", NOTHING))
                        i++
                    }

                    c == ')' -> {
                        tokens.add(Token(Type.CLOSE, ")", NOTHING))
                        i++
                    }

                    else -> {
                        val exclude = c == '-' && i + 1 < search.length && !search[i + 1].isWhitespace()
                        if (exclude) while (i < search.length && search[i] == '-') i++
                        val quoted = i < search.length && search[i] == '"'
                        val start = if (quoted) i + 1 else i
                        i = start
                        while (i < search.length && if (quoted) search[i] != '"' else !endsWord(search[i])) i++
                        var word = search.substring(start, i)
                        if (quoted && i < search.length) i++
                        var prefix = false
                        if (quoted) {
                            prefix = i < search.length && search[i] == '*'
                            if (prefix) i++
                        } else if (word.length > 1 && word.endsWith('*')) {
                            prefix = true
                            word = word.dropLast(1)
                        }
                        val text = quote(word) + if (prefix && word.any { it.isLetterOrDigit() }) "*" else ""
                        when {
                            exclude -> if (word.any { it.isLetterOrDigit() }) excluded.add(text)
                            !quoted && (word == "AND" || word == "OR" || word == "NOT") -> tokens.add(Token(Type.OPERATOR, word, text))
                            else -> tokens.add(Token(Type.OPERAND, text))
                        }
                    }
                }
            }
            if (tokens.isEmpty()) return NOTHING
            val wanted = FtsQuery(tokens).toMatch()
            if (excluded.isEmpty()) return wanted
            return "($wanted) NOT (${excluded.joinToString(" OR ")})"
        }

        private fun endsWord(c: Char) = c.isWhitespace() || c == '(' || c == ')' || c == '"'

        /**
         * FTS5 reads the expression as a C string, so a NUL would end it early; and half an emoji
         * would take the closing quote with it when SQLite turns the text into UTF-8.
         */
        private fun quote(word: String): String {
            if (word.isNotEmpty() && word.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' } && word !in KEYWORDS) return word
            val out = StringBuilder(word.length + 2).append('"')
            word.forEachIndexed { i, c ->
                val whole =
                    when {
                        c.isHighSurrogate() -> word.getOrNull(i + 1)?.isLowSurrogate() == true
                        c.isLowSurrogate() -> word.getOrNull(i - 1)?.isHighSurrogate() == true
                        else -> c != '\u0000'
                    }
                out.append(if (whole) c else ' ')
            }
            return out.append('"').toString()
        }
    }
}
