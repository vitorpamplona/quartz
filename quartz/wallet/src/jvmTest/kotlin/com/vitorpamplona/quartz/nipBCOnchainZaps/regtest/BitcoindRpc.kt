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
package com.vitorpamplona.quartz.nipBCOnchainZaps.regtest

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64

/**
 * Bitcoin Core's JSON-RPC, as much of it as the regtest checks use. [url] is
 * `http://user:password@host:port`, the form `tools/bitcoind-regtest/run.sh` hands the tests.
 */
class BitcoindRpc(
    url: String,
) {
    private val uri = URI(url)
    private val base = "${uri.scheme}://${uri.host}:${uri.port}"
    private val auth = "Basic " + Base64.getEncoder().encodeToString((uri.userInfo ?: "").toByteArray())
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()

    class RpcException(
        val code: Int,
        message: String,
    ) : RuntimeException("bitcoind error $code: $message")

    /** Calls [method] with positional [params]: strings, numbers, booleans, JSON, lists or maps of them. */
    fun call(
        method: String,
        vararg params: Any?,
        wallet: String? = null,
    ): JsonElement = send(method, JsonArray(params.map(::toJson)), wallet)

    /** Calls [method] with named parameters, for calls whose positional form has many optional ones. */
    fun callNamed(
        method: String,
        params: Map<String, Any?>,
        wallet: String? = null,
    ): JsonElement = send(method, toJson(params), wallet)

    private fun send(
        method: String,
        params: JsonElement,
        wallet: String?,
    ): JsonElement {
        val body =
            buildJsonObject {
                put("jsonrpc", "1.0")
                put("id", "quartz")
                put("method", method)
                put("params", params)
            }
        val request =
            HttpRequest
                .newBuilder(URI(base + (wallet?.let { "/wallet/$it" } ?: "/")))
                .header("Authorization", auth)
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        // Bitcoin Core answers an RPC error with HTTP 500 and the error in the body.
        val json =
            runCatching { Json.parseToJsonElement(response.body()).jsonObject }
                .getOrElse { throw IllegalStateException("bitcoind answered HTTP ${response.statusCode()}: ${response.body()}") }
        val error = json["error"]
        if (error != null && error !is JsonNull) {
            val e = error.jsonObject
            throw RpcException(e["code"]?.jsonPrimitive?.content?.toInt() ?: 0, e["message"]?.jsonPrimitive?.content ?: error.toString())
        }
        return json["result"] ?: JsonNull
    }

    private fun toJson(value: Any?): JsonElement =
        when (value) {
            null -> JsonNull
            is JsonElement -> value
            is String -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is List<*> -> JsonArray(value.map(::toJson))
            is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to toJson(v) })
            else -> throw IllegalArgumentException("no JSON form for ${value::class}")
        }

    companion object {
        /** An amount in sats as the BTC decimal string the RPCs take, never a lossy double. */
        fun btc(sats: Long): String = BigDecimal(sats).movePointLeft(8).toPlainString()

        /** A BTC amount from an RPC result, in sats. */
        fun sats(btc: JsonElement): Long =
            BigDecimal(btc.jsonPrimitive.content)
                .movePointRight(8)
                .longValueExact()

        val JsonElement.str: String get() = jsonPrimitive.content
        val JsonElement.arr: JsonArray get() = jsonArray
        val JsonElement.obj: JsonObject get() = jsonObject
    }
}
