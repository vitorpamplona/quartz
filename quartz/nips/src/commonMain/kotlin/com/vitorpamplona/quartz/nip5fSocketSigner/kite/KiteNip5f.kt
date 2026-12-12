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
package com.vitorpamplona.quartz.nip5fSocketSigner.kite

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.kite.KiteReader
import com.vitorpamplona.quartz.nip01Core.kite.KiteWriter
import com.vitorpamplona.quartz.nip01Core.kite.atNumber
import com.vitorpamplona.quartz.nip01Core.kite.forEachField
import com.vitorpamplona.quartz.nip01Core.kite.takeNull
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fError
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fInvalidMessage
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fMessage
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fRequest
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fResponse
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fSignerHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fValue

/*
 * NIP-5F lines, one JSON object each, read and written in one pass over the line. Params and
 * results stay slices of the line ([Nip5fValue]) until the method that owns them decodes them,
 * so the line is never copied into a tree.
 */

/** One NIP-5F object; malformed JSON fails, a well-formed object that is no message is [Nip5fInvalidMessage]. */
internal fun KiteReader.readNip5fMessage(): Nip5fMessage {
    var hasIdKey = false
    var id: String? = null
    var hasMethod = false
    var method: String? = null
    var params: List<Nip5fValue> = emptyList()
    var paramsInvalid = false
    var hasResult = false
    var result: Nip5fValue? = null
    var hasError = false
    var error: Nip5fError? = null
    var secret: String? = null
    var hasSupportedMethods = false
    var supportedMethods: List<String> = emptyList()
    var hasName = false
    var name: String? = null
    var hasClient = false
    var client: String? = null
    var url: String? = null
    var image: String? = null

    forEachField { key ->
        when (key) {
            "id" -> {
                hasIdKey = true
                id = scalarText()
            }

            "method" -> {
                hasMethod = true
                method = stringOrSkip()
            }

            "params" -> {
                when {
                    s[i] == '[' -> {
                        params = valueSlices()
                        paramsInvalid = false
                    }

                    takeNull() -> {
                        params = emptyList()
                    }

                    else -> {
                        skipValue(1)
                        paramsInvalid = true
                    }
                }
            }

            "result" -> {
                hasResult = true
                result = if (takeNull()) null else slice()
            }

            "error" -> {
                hasError = true
                error = readNip5fError()
            }

            "secret" -> {
                secret = stringOrSkip()
            }

            "supported_methods" -> {
                hasSupportedMethods = true
                supportedMethods = scalarTexts()
            }

            "name" -> {
                hasName = true
                name = stringOrSkip()
            }

            "client" -> {
                hasClient = true
                client = stringOrSkip()
            }

            "url" -> {
                url = stringOrSkip()
            }

            "image" -> {
                image = stringOrSkip()
            }

            else -> {
                skipValue(1)
            }
        }
    }

    if (hasMethod) {
        val requestId = id ?: return Nip5fInvalidMessage(null, "request without an id")
        val methodName = method ?: return Nip5fInvalidMessage(requestId, "method must be a string")
        if (paramsInvalid) return Nip5fInvalidMessage(requestId, "params must be an array")
        return Nip5fRequest(requestId, methodName, params)
    }
    if (hasSupportedMethods || (hasName && !hasIdKey && !hasClient)) {
        return Nip5fSignerHello(name ?: "", supportedMethods)
    }
    if (hasResult || hasError) return Nip5fResponse(id, result, error, secret)
    if (!hasIdKey) return Nip5fClientHello(client, url, image, secret)
    return Nip5fInvalidMessage(id, "neither a request nor a response")
}

/** A string, or null after skipping any other value. */
private fun KiteReader.stringOrSkip(): String? {
    if (s[i] == '"') return readString()
    skipValue(1)
    return null
}

/** A scalar's text: a string as it is, a number or boolean by its text; null for `null` or a container. */
private fun KiteReader.scalarText(): String? =
    when (s[i]) {
        '"' -> {
            readString()
        }

        't' -> {
            literal("true", "true")
        }

        'f' -> {
            literal("false", "false")
        }

        'n' -> {
            literal("null", "")
            null
        }

        '{', '[' -> {
            skipValue(1)
            null
        }

        else -> {
            numberText()
        }
    }

/** An array's scalars by their text, nulls and containers left out; anything but an array is empty. */
private fun KiteReader.scalarTexts(): List<String> {
    if (s[i] != '[') {
        skipValue(1)
        return emptyList()
    }
    i++
    if (peek() == ']') {
        i++
        return emptyList()
    }
    val out = ArrayList<String>(8)
    while (true) {
        peek()
        scalarText()?.let(out::add)
        val c = peek()
        i++
        if (c == ',') continue
        if (c == ']') return out
        i--
        fail("expected ',' or ']'")
    }
}

/** The value at the cursor as a slice of the line. */
private fun KiteReader.slice(): Nip5fValue {
    val start = i
    skipValue(1)
    return Nip5fValue(s, start, i)
}

/** An array's values, each a slice of the line. */
private fun KiteReader.valueSlices(): List<Nip5fValue> {
    i++
    if (peek() == ']') {
        i++
        return emptyList()
    }
    val out = ArrayList<Nip5fValue>(4)
    while (true) {
        peek()
        val start = i
        skipValue(2)
        out.add(Nip5fValue(s, start, i))
        val c = peek()
        i++
        if (c == ',') continue
        if (c == ']') return out
        i--
        fail("expected ',' or ']'")
    }
}

/** `{"code","message"}`, or null for `null`. Anything else is an internal error carrying its text. */
private fun KiteReader.readNip5fError(): Nip5fError? {
    if (takeNull()) return null
    if (s[i] != '{') {
        val start = i
        skipValue(1)
        return Nip5fError(Nip5fError.INTERNAL, s.substring(start, i))
    }
    var code = Nip5fError.INTERNAL
    var message = ""
    forEachField { key ->
        when (key) {
            "code" -> {
                code = scalarText()?.toIntOrNull() ?: Nip5fError.INTERNAL
            }

            "message" -> {
                message = stringOrSkip() ?: ""
            }

            else -> {
                skipValue(2)
            }
        }
    }
    return Nip5fError(code, message)
}

/** Skips the one value in the range and returns where it starts (high half) and ends (low half). */
internal fun KiteReader.skipNip5fValue(): Long {
    peek()
    val start = i
    skipValue(1)
    return (start.toLong() shl 32) or i.toLong()
}

/** `[{"type":…,"kind":…}]`; anything else fails. */
internal fun KiteReader.readNip5fPermissions(): List<Nip5fPermission> {
    if (peek() != '[') fail("expected an array")
    i++
    if (peek() == ']') {
        i++
        return emptyList()
    }
    val out = ArrayList<Nip5fPermission>(4)
    while (true) {
        if (peek() != '{') fail("expected a permission object")
        var type: String? = null
        var kind: Int? = null
        forEachField { key ->
            when (key) {
                "type" -> {
                    type = if (s[i] == '"') readString() else fail("type must be a string")
                }

                "kind" -> {
                    kind =
                        when {
                            takeNull() -> null
                            atNumber() -> numberText().toIntOrNull() ?: fail("kind must be an integer")
                            else -> fail("kind must be an integer")
                        }
                }

                else -> {
                    skipValue(3)
                }
            }
        }
        out.add(Nip5fPermission(type ?: fail("a permission needs a type"), kind))
        val c = peek()
        i++
        if (c == ',') continue
        if (c == ']') return out
        i--
        fail("expected ',' or ']'")
    }
}

private const val T_KIND = 1
private const val T_CONTENT = 2
private const val T_CREATED_AT = 4
private const val T_TAGS = 8
private const val T_ALL = T_KIND or T_CONTENT or T_CREATED_AT or T_TAGS

/**
 * A `sign_event` template, strictly: exactly `kind`, `content`, `tags` and `created_at`, with
 * their JSON types. Malformed JSON fails; a well-formed value that isn't a template is a failure
 * [Result] that says why.
 */
internal fun KiteReader.readNip5fTemplate(): Result<EventTemplate<Event>> {
    if (peek() != '{') {
        skipValue(1)
        return invalid("the template must be a JSON object")
    }
    var seen = 0
    var other = false
    var kind: Long? = null
    var content: String? = null
    var createdAt: Long? = null
    var tags: Array<Array<String>>? = null
    var tagsError: String? = null
    forEachField { key ->
        when (key) {
            "kind" -> {
                seen = seen or T_KIND
                kind = integerOrSkip()
            }

            "content" -> {
                seen = seen or T_CONTENT
                content = stringOrSkip()
            }

            "created_at" -> {
                seen = seen or T_CREATED_AT
                createdAt = integerOrSkip()
            }

            "tags" -> {
                seen = seen or T_TAGS
                tagsError = null
                tags = strictTags { reason -> if (tagsError == null) tagsError = reason }
            }

            else -> {
                other = true
                skipValue(2)
            }
        }
    }
    if (other || seen != T_ALL) return invalid("the template must have exactly kind, content, tags and created_at")
    val k = kind?.takeIf { it in 0..65535 } ?: return invalid("kind must be an integer between 0 and 65535")
    val text = content ?: return invalid("content must be a string")
    val at = createdAt?.takeIf { it >= 0 } ?: return invalid("created_at must be a non-negative integer")
    tagsError?.let { return invalid(it) }
    return Result.success(EventTemplate(at, k.toInt(), tags!!, text))
}

private fun invalid(reason: String): Result<EventTemplate<Event>> = Result.failure(IllegalArgumentException(reason))

/** An integer's value; null (after skipping it) for a string, a fraction or anything else. */
private fun KiteReader.integerOrSkip(): Long? {
    if (atNumber()) return numberText().toLongOrNull()
    skipValue(2)
    return null
}

/** Tags as arrays of strings, nothing else: what is wrong goes to [onInvalid], and reading goes on. */
private inline fun KiteReader.strictTags(onInvalid: (String) -> Unit): Array<Array<String>> {
    if (s[i] != '[') {
        skipValue(2)
        onInvalid("tags must be an array")
        return EMPTY_TAGS
    }
    i++
    if (peek() == ']') {
        i++
        return EMPTY_TAGS
    }
    val tags = ArrayList<Array<String>>()
    while (true) {
        if (peek() == '[') {
            i++
            val values = ArrayList<String>(4)
            if (peek() == ']') {
                i++
            } else {
                while (true) {
                    if (peek() == '"') {
                        values.add(readString())
                    } else {
                        skipValue(3)
                        onInvalid("each tag value must be a string")
                    }
                    val c = peek()
                    i++
                    if (c == ',') continue
                    if (c == ']') break
                    i--
                    fail("expected ',' or ']'")
                }
            }
            tags.add(values.toTypedArray())
        } else {
            skipValue(3)
            onInvalid("each tag must be an array")
        }
        val c = peek()
        i++
        if (c == ',') continue
        if (c == ']') return tags.toTypedArray()
        i--
        fail("expected ',' or ']'")
    }
}

private val EMPTY_TAGS = emptyArray<Array<String>>()

/** One NIP-5F line, without its newline. */
internal fun KiteWriter.nip5fMessage(message: Nip5fMessage) {
    when (message) {
        is Nip5fSignerHello -> {
            raw("{\"name\":")
            string(message.name)
            raw(",\"supported_methods\":")
            strings(message.supportedMethods)
            raw('}')
        }

        is Nip5fClientHello -> {
            raw('{')
            var first = true

            fun field(
                key: String,
                value: String?,
            ) {
                if (value == null) return
                raw(if (first) "\"$key\":" else ",\"$key\":")
                first = false
                string(value)
            }
            field("client", message.client)
            field("url", message.url)
            field("image", message.image)
            field("secret", message.secret)
            raw('}')
        }

        is Nip5fRequest -> {
            var size = 48 + message.id.length + message.method.length
            message.params.forEach { size += it.length + 1 }
            reserve(size)
            raw("{\"id\":")
            string(message.id)
            raw(",\"method\":")
            string(message.method)
            raw(",\"params\":[")
            message.params.forEachIndexed { k, value ->
                if (k > 0) raw(',')
                value.appendTo(sb)
            }
            raw("]}")
        }

        is Nip5fResponse -> {
            reserve(64 + (message.result?.length ?: 0))
            raw("{\"id\":")
            message.id?.let { string(it) } ?: raw("null")
            raw(",\"result\":")
            message.result?.appendTo(sb) ?: raw("null")
            message.secret?.let {
                raw(",\"secret\":")
                string(it)
            }
            raw(",\"error\":")
            val error = message.error
            if (error == null) {
                raw("null")
            } else {
                raw("{\"code\":")
                number(error.code)
                raw(",\"message\":")
                string(error.message)
                raw('}')
            }
            raw('}')
        }

        is Nip5fInvalidMessage -> {
            nip5fMessage(Nip5fResponse(message.id, null, Nip5fError.invalidRequest(message.reason)))
        }
    }
}

/** NIP-55 permissions as a JSON array. */
internal fun KiteWriter.nip5fPermissions(permissions: List<Nip5fPermission>) {
    raw('[')
    permissions.forEachIndexed { k, p ->
        if (k > 0) raw(',')
        raw("{\"type\":")
        string(p.type)
        p.kind?.let {
            raw(",\"kind\":")
            number(it)
        }
        raw('}')
    }
    raw(']')
}
