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
package com.vitorpamplona.quartz.nip11RelayInfo

import com.vitorpamplona.quartz.utils.Log
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * A number of a NIP-11 document, whatever way the relay wrote it. Relays put values no `Int`
 * holds in `limitation` (`"max_limit": 9999999999` for "no limit"), and one failed field fails
 * the whole document, the relay's name and supported NIPs with it. So a number past the `Int`
 * range becomes its nearest end, a number in quotes or written as `500.0` is read as the number
 * it is, and anything else is a field the relay left out.
 */
internal object FlexibleIntSerializer : KSerializer<Int?> {
    // A JSON number only: toDouble() also reads "1d", "0x1p3" and "NaN" on some platforms.
    private val NUMBER = Regex("-?[0-9]+(\\.[0-9]+)?([eE][-+]?[0-9]+)?")

    @OptIn(ExperimentalSerializationApi::class)
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("FlexibleInt", PrimitiveKind.INT).nullable

    override fun deserialize(decoder: Decoder): Int? {
        require(decoder is JsonDecoder) { "This serializer can only be used with Json format" }
        return parse(decoder.decodeJsonElement())
    }

    @OptIn(ExperimentalSerializationApi::class)
    override fun serialize(
        encoder: Encoder,
        value: Int?,
    ) {
        if (value == null) encoder.encodeNull() else encoder.encodeInt(value)
    }

    fun parse(element: JsonElement?): Int? {
        if (element == null || element is JsonNull) return null
        val number = (element as? JsonPrimitive)?.content?.trim()?.takeIf { NUMBER.matches(it) }
        val value = number?.toLongOrNull() ?: number?.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 || it.isInfinite() }?.toLong()
        if (value == null) {
            Log.w("FlexibleIntSerializer") { "Not a whole number, read as absent: $element" }
            return null
        }
        return value.coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
    }
}
