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

import androidx.sqlite.SQLITE_DATA_BLOB
import androidx.sqlite.SQLiteStatement
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/*
 * Event text SQLite must give back char for char, because the event's id and signature cover it.
 *
 * The drivers pass text as UTF-16, and SQLite's conversion is not lossless: it takes a leading
 * U+FEFF for a byte order mark and drops it, and turns U+FFFE, U+FFFF and unpaired surrogates into
 * U+FFFD. The native driver ends the text it reads at its first NUL. An event holding one was
 * answered OK, then served with a signature that no longer verified.
 */

private const val BYTE_ORDER_MARK = '\uFEFF'

/** U+FFFE and U+FFFF: valid in JSON and in UTF-8, replaced by SQLite. */
private fun Char.isNoncharacter() = code >= 0xFFFE

private fun survivesSqliteText(text: String): Boolean {
    if (text.isEmpty()) return true
    if (text[0] == BYTE_ORDER_MARK) return false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c == '\u0000') return false
        // Every other char SQLite changes is a surrogate or above them.
        if (c >= Char.MIN_SURROGATE) {
            if (c.isNoncharacter()) return false
            if (c.isSurrogate()) {
                if (!c.isHighSurrogate() || i + 1 >= text.length || !text[i + 1].isLowSurrogate()) return false
                i++
            }
        }
        i++
    }
    return true
}

/** Binds an event's `content`: as text, or as a blob holding `[["<content>"]]` when SQLite would change the text. */
internal fun SQLiteStatement.bindContent(
    index: Int,
    content: String,
) {
    if (survivesSqliteText(content)) {
        bindText(index, content)
    } else {
        // JSON escapes an unpaired surrogate, which has no UTF-8 of its own.
        bindBlob(index, OptimizedJsonMapper.toJson(arrayOf(arrayOf(content))).encodeToByteArray())
    }
}

/** Reads what [bindContent] wrote. */
internal fun SQLiteStatement.getContent(index: Int): String =
    if (getColumnType(index) == SQLITE_DATA_BLOB) {
        OptimizedJsonMapper.fromJsonToTagArray(getBlob(index).decodeToString())[0][0]
    } else {
        getText(index)
    }

/** An event's tags as the JSON the `tags` column holds, with what SQLite would change written as a JSON escape. */
internal fun tagsColumnJson(tags: TagArray): String {
    val json = OptimizedJsonMapper.toJson(tags)
    // The writer already escapes unpaired surrogates, and `[` keeps a byte order mark off the start.
    if (json.none { it.isNoncharacter() }) return json
    return buildString(json.length + 16) {
        for (c in json) if (c.isNoncharacter()) append("\\u").append(c.code.toString(16)) else append(c)
    }
}
