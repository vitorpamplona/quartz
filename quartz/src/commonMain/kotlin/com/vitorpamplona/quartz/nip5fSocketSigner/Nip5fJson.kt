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
package com.vitorpamplona.quartz.nip5fSocketSigner

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The NIP-5F wire: one JSON object per line. The messages are few and short, so they go
 * through kotlinx's JSON tree rather than a streaming codec.
 */
object Nip5fJson {
    private val json = Json { isLenient = false }

    /** Reads one line, never throwing: anything that isn't a NIP-5F message is a [Nip5fInvalidMessage]. */
    fun parse(line: String): Nip5fMessage {
        val obj =
            try {
                json.parseToJsonElement(line) as? JsonObject
            } catch (e: Exception) {
                null
            } ?: return Nip5fInvalidMessage(null, "not a JSON object")

        val idElement = obj["id"]
        val id = idElement?.idText()
        val method = obj["method"]

        if (method != null) {
            if (id == null) return Nip5fInvalidMessage(null, "request without an id")
            val methodName = (method as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return Nip5fInvalidMessage(id, "method must be a string")
            val params =
                when (val p = obj["params"]) {
                    null, JsonNull -> JsonArray(emptyList())
                    is JsonArray -> p
                    else -> return Nip5fInvalidMessage(id, "params must be an array")
                }
            return Nip5fRequest(id, methodName, params)
        }

        if (obj.containsKey("supported_methods") || (obj.containsKey("name") && idElement == null && !obj.containsKey("client"))) {
            val methods = (obj["supported_methods"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()
            return Nip5fSignerHello(obj.string("name") ?: "", methods)
        }

        if (obj.containsKey("result") || obj.containsKey("error")) {
            return Nip5fResponse(
                id = id,
                result = obj["result"]?.takeIf { it != JsonNull },
                error = obj["error"]?.let(::parseError),
                secret = obj.string("secret"),
            )
        }

        if (idElement == null) {
            return Nip5fClientHello(
                client = obj.string("client"),
                url = obj.string("url"),
                image = obj.string("image"),
                secret = obj.string("secret"),
            )
        }

        return Nip5fInvalidMessage(id, "neither a request nor a response")
    }

    private fun JsonElement.idText(): String? =
        when (this) {
            JsonNull -> null
            is JsonPrimitive -> content
            else -> null
        }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun parseError(element: JsonElement): Nip5fError? {
        if (element == JsonNull) return null
        val obj = element as? JsonObject ?: return Nip5fError(Nip5fError.INTERNAL, element.toString())
        val code = (obj["code"] as? JsonPrimitive)?.intOrNull ?: Nip5fError.INTERNAL
        val message = obj.string("message") ?: ""
        return Nip5fError(code, message)
    }

    fun write(message: Nip5fMessage): String =
        when (message) {
            is Nip5fSignerHello -> {
                buildJsonObject {
                    put("name", message.name)
                    put("supported_methods", JsonArray(message.supportedMethods.map(::JsonPrimitive)))
                }.toString()
            }

            is Nip5fClientHello -> {
                buildJsonObject {
                    message.client?.let { put("client", it) }
                    message.url?.let { put("url", it) }
                    message.image?.let { put("image", it) }
                    message.secret?.let { put("secret", it) }
                }.toString()
            }

            is Nip5fRequest -> {
                buildJsonObject {
                    put("id", message.id)
                    put("method", message.method)
                    put("params", message.params)
                }.toString()
            }

            is Nip5fResponse -> {
                buildJsonObject {
                    put("id", message.id?.let(::JsonPrimitive) ?: JsonNull)
                    put("result", message.result ?: JsonNull)
                    message.secret?.let { put("secret", it) }
                    put(
                        "error",
                        message.error?.let {
                            buildJsonObject {
                                put("code", it.code)
                                put("message", it.message)
                            }
                        } ?: JsonNull,
                    )
                }.toString()
            }

            is Nip5fInvalidMessage -> {
                write(Nip5fResponse(message.id, null, Nip5fError.invalidRequest(message.reason)))
            }
        }

    /** NIP-55 permissions as a JSON array. */
    fun permissions(permissions: List<Nip5fPermission>): JsonArray =
        buildJsonArray {
            permissions.forEach { p ->
                add(
                    buildJsonObject {
                        put("type", p.type)
                        p.kind?.let { put("kind", it) }
                    },
                )
            }
        }

    /** Reads `[{"type":…,"kind":…}]`, or null when it isn't one. */
    fun parsePermissions(element: JsonElement): List<Nip5fPermission>? {
        val array = element as? JsonArray ?: return null
        return array.map { item ->
            val obj = item as? JsonObject ?: return null
            val type = obj.string("type") ?: return null
            val kind =
                when (val k = obj["kind"]) {
                    null, JsonNull -> null
                    is JsonPrimitive -> if (k.isString) return null else (k.intOrNull ?: return null)
                    else -> return null
                }
            Nip5fPermission(type, kind)
        }
    }

    /** The `sign_event` template: exactly `kind`, `content`, `tags` and `created_at`. */
    fun template(
        createdAt: Long,
        kind: Int,
        tags: Array<Array<String>>,
        content: String,
    ): JsonObject =
        buildJsonObject {
            put("kind", kind)
            put("content", content)
            put("tags", JsonArray(tags.map { tag -> JsonArray(tag.map(::JsonPrimitive)) }))
            put("created_at", createdAt)
        }

    private val TEMPLATE_KEYS = setOf("kind", "content", "tags", "created_at")

    /**
     * Reads a `sign_event` template, or says why it can't: an object with exactly `kind`,
     * `content`, `tags` and `created_at`. A JSON string, or `pubkey`, `id` or `sig`, is invalid.
     */
    fun parseTemplate(element: JsonElement): Result<EventTemplate<Event>> {
        val obj = element as? JsonObject ?: return Result.failure(IllegalArgumentException("the template must be a JSON object"))
        if (obj.keys != TEMPLATE_KEYS) return Result.failure(IllegalArgumentException("the template must have exactly kind, content, tags and created_at"))

        val kind =
            (obj["kind"] as? JsonPrimitive)
                ?.takeIf { !it.isString }
                ?.longOrNull
                ?.takeIf { it in 0..65535 }
                ?.toInt()
                ?: return Result.failure(IllegalArgumentException("kind must be an integer between 0 and 65535"))
        val content = obj.string("content") ?: return Result.failure(IllegalArgumentException("content must be a string"))
        val createdAt =
            (obj["created_at"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull?.takeIf { it >= 0 }
                ?: return Result.failure(IllegalArgumentException("created_at must be a non-negative integer"))
        val tagsArray = obj["tags"] as? JsonArray ?: return Result.failure(IllegalArgumentException("tags must be an array"))
        val tags =
            Array(tagsArray.size) { i ->
                val tag = tagsArray[i] as? JsonArray ?: return Result.failure(IllegalArgumentException("each tag must be an array"))
                Array(tag.size) { j ->
                    (tag[j] as? JsonPrimitive)?.takeIf { it.isString }?.content
                        ?: return Result.failure(IllegalArgumentException("each tag value must be a string"))
                }
            }
        return Result.success(EventTemplate(createdAt, kind, tags, content))
    }

    /** A signed event as a JSON object, the `sign_event` result. */
    fun event(event: Event): JsonElement = json.parseToJsonElement(event.toJson())

    /** The `sign_event` result back into an [Event]. */
    fun parseEvent(element: JsonElement): Event? =
        when (element) {
            is JsonObject -> Event.fromJsonOrNull(element.toString())
            else -> null
        }
}
