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
package com.vitorpamplona.quartz.nip01Core.metadata

import kotlin.math.floor
import kotlin.math.pow

/**
 * Reads kind 0's content into a [UserMetadata] without kotlinx.serialization, which this read
 * alone used to pull into every app that shows a profile. It accepts and builds exactly what
 * `JsonMapper.jsonInstance.decodeFromString(UserMetadata.serializer(), content)` did (a lenient
 * `Json` that ignores unknown keys, with [TolerantStringSerializer], [TolerantBooleanSerializer]
 * and [BirthdayTolerantSerializer] on the fields): `UserMetadataParityTest` and
 * `UserMetadataCaptureParityTest` hold the two to the same result on every input they try.
 *
 * So it follows kotlinx's lexer (1.13) where that is looser than JSON: an unquoted word is a
 * string (or `null`), a missing comma between two fields is accepted, an unknown field's value is
 * skipped by matching its brackets and strings only, a field's value may nest 399 levels and no
 * more, and raw control characters inside a string are kept. A field's value is read the way the
 * tolerant serializers read it:
 * - a string field takes a string or any other bare word (a number, `true`), or the one
 *   non-null word of a one-element array; `null`, objects and other arrays read as absent.
 * - `bot` takes `true` or `false` in any case, quoted or not; anything else reads as absent.
 * - `birthday` takes an object whose `year`, `month` and `day` are integers (quoted or not,
 *   with an exponent that leaves an integer) or `null`; any other object or value reads as
 *   absent, not as a failure.
 *
 * Every failure is an [IllegalArgumentException]. A reader holds the cursor of one parse.
 */
internal class UserMetadataReader private constructor(
    private val s: String,
) {
    private val n = s.length
    private var i = 0

    /** Whether the last [lenientString] was quoted. */
    private var quoted = false

    /** The content of the last literal [readElement] read. */
    private var literal: String? = null

    /** For a top-level array: its only element's content, when that element is a non-null literal. */
    private var arraySingle: String? = null

    private var sb: StringBuilder? = null

    private fun fail(msg: String): Nothing = throw IllegalArgumentException("$msg at offset $i")

    // ---- tokens, as kotlinx's AbstractJsonLexer and StringJsonLexer read them

    private fun skipWs() {
        while (i < n) {
            val c = s[i]
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') i++ else return
        }
    }

    /** The class of the next token, after whitespace, without consuming it. */
    private fun peekToken(): Int {
        skipWs()
        return if (i < n) tokenClass(s[i]) else TC_EOF
    }

    /** The class of the next token, after whitespace, consuming its first character. */
    private fun nextToken(): Int {
        skipWs()
        return if (i < n) tokenClass(s[i++]) else TC_EOF
    }

    private fun expect(c: Char) {
        skipWs()
        if (i >= n || s[i] != c) fail("expected '$c'")
        i++
    }

    private fun tryComma(): Boolean {
        skipWs()
        if (i < n && s[i] == ',') {
            i++
            return true
        }
        return false
    }

    private fun canConsumeValue(): Boolean {
        skipWs()
        if (i >= n) return false
        val c = s[i]
        return c != '}' && c != ']' && c != ':' && c != ','
    }

    // ---- strings

    /**
     * Position of the next backslash at or after the last search, -1 when there is none, -2 before
     * the first search: found with `indexOf`, so a content without escapes is scanned once.
     */
    private var nextBackslash = -2

    private fun backslashFrom(from: Int): Int {
        val known = nextBackslash
        if (known == -2 || (known in 0 until from)) nextBackslash = s.indexOf('\\', from)
        return nextBackslash
    }

    /** A quoted string, decoded; the cursor ends past its closing quote (kotlinx's `consumeKeyString`). */
    private fun quotedString(): String {
        expect('"')
        val start = i
        val close = s.indexOf('"', start)
        if (close < 0) fail("unterminated string")
        val bs = backslashFrom(start)
        if (bs < 0 || bs > close) {
            i = close + 1
            return s.substring(start, close)
        }
        val b = sb?.also { it.setLength(0) } ?: StringBuilder().also { sb = it }
        b.append(s, start, bs)
        var p = bs
        var run = bs
        while (true) {
            if (p >= n) fail("unterminated string")
            val c = s[p]
            if (c == '"') break
            if (c == '\\') {
                b.append(s, run, p)
                p = escape(p + 1, b)
                run = p
            } else {
                p++
            }
        }
        b.append(s, run, p)
        i = p + 1
        return b.toString()
    }

    /** Checks a quoted string as [quotedString] reads it, without building it. */
    private fun skipQuotedString() {
        expect('"')
        val close = s.indexOf('"', i)
        if (close < 0) fail("unterminated string")
        val bs = backslashFrom(i)
        if (bs < 0 || bs > close) {
            i = close + 1
            return
        }
        var p = bs
        while (true) {
            if (p >= n) fail("unterminated string")
            val c = s[p]
            if (c == '"') break
            p = if (c == '\\') escape(p + 1, null) else p + 1
        }
        i = p + 1
    }

    /** Decodes the escape whose letter is at [p] into [out] (when given); returns the position after it. */
    private fun escape(
        p: Int,
        out: StringBuilder?,
    ): Int {
        if (p >= n) {
            i = p
            fail("unterminated escape")
        }
        val c = s[p]
        if (c == 'u') {
            // kotlinx wants a character after the four digits (the closing quote, at least).
            if (p + 1 + 4 >= n) {
                i = p
                fail("unterminated unicode escape")
            }
            val code = (hex(p + 1) shl 12) + (hex(p + 2) shl 8) + (hex(p + 3) shl 4) + hex(p + 4)
            out?.append(code.toChar())
            return p + 5
        }
        val decoded =
            when (c) {
                'b' -> {
                    '\b'
                }

                't' -> {
                    '\t'
                }

                'n' -> {
                    '\n'
                }

                'f' -> {
                    '\u000c'
                }

                'r' -> {
                    '\r'
                }

                '/' -> {
                    '/'
                }

                '"' -> {
                    '"'
                }

                '\\' -> {
                    '\\'
                }

                else -> {
                    i = p
                    fail("invalid escape")
                }
            }
        out?.append(decoded)
        return p + 1
    }

    private fun hex(p: Int): Int {
        val c = s[p]
        return when (c) {
            in '0'..'9' -> {
                c - '0'
            }

            in 'a'..'f' -> {
                c - 'a' + 10
            }

            in 'A'..'F' -> {
                c - 'A' + 10
            }

            else -> {
                i = p
                fail("invalid unicode escape")
            }
        }
    }

    /** A quoted string, or a run of bare characters (kotlinx's `consumeStringLenient`); sets [quoted]. */
    private fun lenientString(): String {
        skipWs()
        if (i >= n) fail("unexpected end of input")
        val tc = tokenClass(s[i])
        if (tc == TC_STRING) {
            quoted = true
            return quotedString()
        }
        if (tc != TC_OTHER) fail("expected the beginning of a string")
        quoted = false
        val start = i
        while (i < n && tokenClass(s[i]) == TC_OTHER) i++
        return s.substring(start, i)
    }

    // ---- values (kotlinx's JsonTreeReader, which the tolerant serializers read a field with)

    /**
     * Reads one value at nesting [depth] (0 for a field's value) and returns its kind; a literal's
     * content goes to [literal]. With [collect], a top-level array leaves its only element's
     * content in [arraySingle]. Objects and arrays are checked, not built.
     */
    private fun readElement(
        depth: Int,
        collect: Boolean = false,
    ): Int =
        when (peekToken()) {
            TC_STRING -> {
                literal = quotedString()
                K_LITERAL
            }

            TC_OTHER -> {
                val word = lenientString()
                if (word == NULL) {
                    K_NULL
                } else {
                    literal = word
                    K_LITERAL
                }
            }

            TC_BEGIN_OBJ -> {
                if (depth + 1 >= MAX_DEPTH) fail("too deeply nested")
                readObject(depth + 1, null)
                K_OBJECT
            }

            TC_BEGIN_LIST -> {
                if (depth + 1 >= MAX_DEPTH) fail("too deeply nested")
                readArray(depth + 1, collect)
                K_ARRAY
            }

            else -> {
                fail("unexpected token")
            }
        }

    /**
     * An object at [depth]. With a [birthday], its `year`, `month` and `day` (the last of each,
     * as a map keeps it) are recorded there.
     */
    private fun readObject(
        depth: Int,
        birthday: BirthdayFields?,
    ) {
        nextToken()
        if (peekToken() == TC_COMMA) fail("unexpected leading comma")
        var last = TC_BEGIN_OBJ
        while (canConsumeValue()) {
            val key = lenientString()
            if (nextToken() != TC_COLON) fail("expected ':'")
            val kind = readElement(depth)
            birthday?.record(key, kind, literal)
            last = nextToken()
            if (last == TC_COMMA) continue
            if (last == TC_END_OBJ) break
            fail("expected ',' or '}'")
        }
        if (last == TC_BEGIN_OBJ) {
            if (nextToken() != TC_END_OBJ) fail("expected '}'")
        } else if (last == TC_COMMA) {
            fail("trailing comma")
        }
    }

    private fun readArray(
        depth: Int,
        collect: Boolean,
    ) {
        nextToken()
        if (peekToken() == TC_COMMA) fail("unexpected leading comma")
        var last = TC_BEGIN_LIST
        var count = 0
        var single: String? = null
        while (canConsumeValue()) {
            val kind = readElement(depth)
            if (collect && count++ == 0 && kind == K_LITERAL) single = literal
            last = nextToken()
            if (last != TC_COMMA) {
                if (last != TC_END_LIST) fail("expected ',' or ']'")
                break
            }
        }
        if (last == TC_BEGIN_LIST) {
            if (nextToken() != TC_END_LIST) fail("expected ']'")
        } else if (last == TC_COMMA) {
            fail("trailing comma")
        }
        if (collect) arraySingle = if (count == 1) single else null
    }

    /** An unknown field's value, as kotlinx's `skipElement` passes over it: brackets and strings are checked, nothing else. */
    private fun skipValue() {
        var tc = peekToken()
        if (tc != TC_BEGIN_LIST && tc != TC_BEGIN_OBJ) {
            if (tc == TC_STRING) skipQuotedString() else lenientString()
            return
        }
        // true for an object, false for an array
        var stack = BooleanArray(16)
        var size = 0
        while (true) {
            tc = peekToken()
            if (tc == TC_STRING) {
                skipQuotedString()
                continue
            }
            when (tc) {
                TC_BEGIN_LIST, TC_BEGIN_OBJ -> {
                    if (size == stack.size) stack = stack.copyOf(size * 2)
                    stack[size++] = tc == TC_BEGIN_OBJ
                }

                TC_END_LIST -> {
                    if (stack[size - 1]) fail("found ] instead of }")
                    size--
                }

                TC_END_OBJ -> {
                    if (!stack[size - 1]) fail("found } instead of ]")
                    size--
                }

                TC_EOF -> {
                    fail("unexpected end of input")
                }
            }
            i++
            if (size == 0) return
        }
    }

    // ---- the fields

    private fun tolerantString(): String? =
        when (readElement(0, collect = true)) {
            K_LITERAL -> literal
            K_ARRAY -> arraySingle
            else -> null
        }

    private fun tolerantBoolean(): Boolean? {
        if (readElement(0) != K_LITERAL) return null
        val word = literal ?: return null
        return when {
            word.equals("true", ignoreCase = true) -> true
            word.equals("false", ignoreCase = true) -> false
            else -> null
        }
    }

    private fun birthday(): Birthday? {
        if (peekToken() != TC_BEGIN_OBJ) {
            readElement(0)
            return null
        }
        val fields = BirthdayFields()
        // A value object at depth 1 can't be too deep.
        readObject(1, fields)
        return fields.toBirthday()
    }

    /**
     * The next key as an index into [FIELDS], or -1 for any other key. A quoted key without
     * escapes, which is nearly every key, is matched in place rather than built as a String.
     */
    private fun fieldKey(): Int {
        skipWs()
        if (i < n && s[i] == '"') {
            val start = i + 1
            val close = s.indexOf('"', start)
            if (close >= 0) {
                val bs = backslashFrom(start)
                if (bs < 0 || bs > close) {
                    i = close + 1
                    return fieldIndex(s, start, close - start)
                }
            }
        }
        val key = lenientString()
        if (!quoted && key == NULL) fail("unexpected null key")
        return fieldIndex(key, 0, key.length)
    }

    private fun readField(
        field: Int,
        m: UserMetadata,
    ) {
        // By position in FIELDS: the parity tests read every field, so a crossed pair fails them.
        when (field) {
            0 -> m.name = tolerantString()
            1 -> m.displayName = tolerantString()
            2 -> m.picture = tolerantString()
            3 -> m.banner = tolerantString()
            4 -> m.website = tolerantString()
            5 -> m.about = tolerantString()
            6 -> m.bot = tolerantBoolean()
            7 -> m.pronouns = tolerantString()
            8 -> m.birthday = birthday()
            9 -> m.nip05 = tolerantString()
            10 -> m.domain = tolerantString()
            11 -> m.lud06 = tolerantString()
            12 -> m.lud16 = tolerantString()
            13 -> m.clinkOffer = tolerantString()
            14 -> m.twitter = tolerantString()
        }
    }

    /** kotlinx's StreamingJsonDecoder over the [UserMetadata] object, then the end of input. */
    private fun readProfile(): UserMetadata {
        expect('{')
        if (peekToken() == TC_COMMA) fail("unexpected leading comma")
        val m = UserMetadata()
        while (true) {
            var hasComma = tryComma()
            var readOne = false
            while (canConsumeValue()) {
                hasComma = false
                val field = fieldKey()
                expect(':')
                if (field >= 0) {
                    readField(field, m)
                    readOne = true
                    break
                }
                skipValue()
                hasComma = tryComma()
            }
            if (readOne) continue
            if (hasComma) fail("trailing comma")
            break
        }
        expect('}')
        skipWs()
        if (i < n) fail("unexpected data after the object")
        return m
    }

    private class BirthdayFields {
        var year = K_ABSENT
        var yearText: String? = null
        var month = K_ABSENT
        var monthText: String? = null
        var day = K_ABSENT
        var dayText: String? = null

        fun record(
            key: String,
            kind: Int,
            text: String?,
        ) {
            when (key) {
                "year" -> {
                    year = kind
                    yearText = text
                }

                "month" -> {
                    month = kind
                    monthText = text
                }

                "day" -> {
                    day = kind
                    dayText = text
                }
            }
        }

        /**
         * The birthday, or null when one of its fields is neither `null` nor an integer: kotlinx
         * failed the whole birthday then, and [BirthdayTolerantSerializer] dropped it.
         */
        fun toBirthday(): Birthday? {
            val b = Birthday()
            b.year = if (year == K_ABSENT || year == K_NULL) null else intOf(year, yearText) ?: return null
            b.month = if (month == K_ABSENT || month == K_NULL) null else intOf(month, monthText) ?: return null
            b.day = if (day == K_ABSENT || day == K_NULL) null else intOf(day, dayText) ?: return null
            return b
        }

        private fun intOf(
            kind: Int,
            text: String?,
        ): Int? = if (kind == K_LITERAL && text != null) kotlinxInt(text) else null
    }

    companion object {
        private const val NULL = "null"
        private const val MAX_DEPTH = 400

        private const val K_ABSENT = 0
        private const val K_NULL = 1
        private const val K_LITERAL = 2
        private const val K_OBJECT = 3
        private const val K_ARRAY = 4

        private const val TC_OTHER = 0
        private const val TC_STRING = 1
        private const val TC_STRING_ESC = 2
        private const val TC_WS = 3
        private const val TC_COMMA = 4
        private const val TC_COLON = 5
        private const val TC_BEGIN_OBJ = 6
        private const val TC_END_OBJ = 7
        private const val TC_BEGIN_LIST = 8
        private const val TC_END_LIST = 9
        private const val TC_EOF = 10
        private const val TC_INVALID = 127

        /** kotlinx's `charToTokenClass`. */
        private fun tokenClass(c: Char): Int {
            val code = c.code
            if (code >= 0x7e) return TC_OTHER
            if (code <= 0x20) return if (c == ' ' || c == '\n' || c == '\r' || c == '\t') TC_WS else TC_INVALID
            return when (c) {
                ',' -> TC_COMMA
                ':' -> TC_COLON
                '{' -> TC_BEGIN_OBJ
                '}' -> TC_END_OBJ
                '[' -> TC_BEGIN_LIST
                ']' -> TC_END_LIST
                '"' -> TC_STRING
                '\\' -> TC_STRING_ESC
                else -> TC_OTHER
            }
        }

        fun read(content: String): UserMetadata = UserMetadataReader(content).readProfile()

        /** The keys [readField] reads, by index; [UserMetadata]'s serial names. */
        internal val FIELDS =
            arrayOf(
                "name",
                "display_name",
                "picture",
                "banner",
                "website",
                "about",
                "bot",
                "pronouns",
                "birthday",
                "nip05",
                "domain",
                "lud06",
                "lud16",
                "clink_offer",
                "twitter",
            )

        private fun fieldIndex(
            text: String,
            start: Int,
            length: Int,
        ): Int {
            for (f in FIELDS.indices) {
                val name = FIELDS[f]
                if (name.length == length && text.regionMatches(start, name, 0, length)) return f
            }
            return -1
        }

        /**
         * [text] as an Int the way kotlinx's tree decoder reads one (`parseLongImpl`, its
         * `consumeNumericLiteralFully`, then the Int range), or null where that fails: whitespace
         * around it, one pair of quotes, a leading minus, and an exponent whose result is a
         * whole number. Same arithmetic, overflow checks included.
         */
        internal fun kotlinxInt(text: String): Int? {
            val len = text.length
            var current = 0
            while (current < len && text[current].isKotlinxWs()) current++
            if (current >= len) return null
            val hasQuotation = text[current] == '"'
            if (hasQuotation && ++current == len) return null
            var accumulator = 0L
            var exponentAccumulator = 0L
            var isNegative = false
            var isExponentPositive = false
            var hasExponent = false
            val start = current
            while (current != len) {
                val ch = text[current]
                if ((ch == 'e' || ch == 'E') && !hasExponent) {
                    if (current == start) return null
                    isExponentPositive = true
                    hasExponent = true
                    ++current
                    continue
                }
                if (ch == '-' && hasExponent) {
                    if (current == start) return null
                    isExponentPositive = false
                    ++current
                    continue
                }
                if (ch == '+' && hasExponent) {
                    if (current == start) return null
                    isExponentPositive = true
                    ++current
                    continue
                }
                if (ch == '-') {
                    if (current != start) return null
                    isNegative = true
                    ++current
                    continue
                }
                if (tokenClass(ch) != TC_OTHER) break
                ++current
                val digit = ch - '0'
                if (digit !in 0..9) return null
                if (hasExponent) {
                    exponentAccumulator = exponentAccumulator * 10 + digit
                    continue
                }
                accumulator = accumulator * 10 - digit
                if (accumulator > 0) return null
            }
            if (start == current || (isNegative && start == current - 1)) return null
            if (hasQuotation) {
                if (current >= len || text[current] != '"') return null
                ++current
            }
            if (hasExponent) {
                val exponent = if (isExponentPositive) 10.0.pow(exponentAccumulator.toDouble()) else 10.0.pow(-exponentAccumulator.toDouble())
                val doubleAccumulator = accumulator.toDouble() * exponent
                if (doubleAccumulator > Long.MAX_VALUE || doubleAccumulator < Long.MIN_VALUE) return null
                if (floor(doubleAccumulator) != doubleAccumulator) return null
                accumulator = doubleAccumulator.toLong()
            }
            val result =
                when {
                    isNegative -> accumulator
                    accumulator != Long.MIN_VALUE -> -accumulator
                    else -> return null
                }
            // consumeNumericLiteralFully: nothing but whitespace after the number
            while (current < len && text[current].isKotlinxWs()) current++
            if (current < len) return null
            return if (result in Int.MIN_VALUE..Int.MAX_VALUE) result.toInt() else null
        }

        private fun Char.isKotlinxWs() = this == ' ' || this == '\n' || this == '\r' || this == '\t'
    }
}
