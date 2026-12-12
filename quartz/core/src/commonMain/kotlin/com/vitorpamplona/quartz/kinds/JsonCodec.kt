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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.nip01Core.core.OptimizedSerializable
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlin.reflect.KClass

/**
 * How a module's [OptimizedSerializable] messages that aren't events (NIP-47's requests and
 * responses, CLINK's offers, …) turn into JSON and back, for `KotlinSerializationMapper` and
 * `OptimizedJsonMapper`. A [KindModule] lists them in [KindModule.jsonCodecs], so `core`
 * serializes a module's messages without naming their classes.
 *
 * [type] is the class `fromJsonTo<T>()` asks for, and encoding picks the first codec whose
 * [type] the value is an instance of.
 */
class JsonCodec<T : OptimizedSerializable>(
    val type: KClass<T>,
    val serializer: KSerializer<T>,
) {
    fun encode(
        json: Json,
        value: OptimizedSerializable,
    ): String {
        @Suppress("UNCHECKED_CAST")
        return json.encodeToString(serializer, value as T)
    }

    fun decode(
        json: Json,
        jsonStr: String,
    ): T = json.decodeFromString(serializer, jsonStr)
}
