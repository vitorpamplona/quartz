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
package com.vitorpamplona.quartz.nip60Cashu.mintApi.ws

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private val json = Json { ignoreUnknownKeys = true }

class NutSeventeenMessagesTest {
    @Test
    fun subscribeRequestRoundTrips() {
        val req =
            WsRequest(
                method = "subscribe",
                params =
                    WsRequestParams(
                        kind = NutSeventeenKinds.BOLT11_MINT_QUOTE,
                        filters = listOf("quote-xyz"),
                        subId = "sub-1",
                    ),
                id = 0L,
            )
        val text = json.encodeToString(WsRequest.serializer(), req)
        val parsed = json.decodeFromString(WsRequest.serializer(), text)
        assertEquals(req, parsed)
        // Make sure the on-wire shape has the expected literal fields —
        // mints will reject anything that doesn't say jsonrpc="2.0".
        val tree = json.parseToJsonElement(text).jsonObject
        assertEquals("2.0", tree["jsonrpc"]?.jsonPrimitive?.content)
        assertEquals("subscribe", tree["method"]?.jsonPrimitive?.content)
    }

    @Test
    fun unsubscribeRequestOmitsKindAndFilters() {
        val req =
            WsRequest(
                method = "unsubscribe",
                params = WsRequestParams(subId = "sub-1"),
                id = 1L,
            )
        val text = json.encodeToString(WsRequest.serializer(), req)
        val tree = json.parseToJsonElement(text).jsonObject
        // params.kind / filters MUST be absent (or null) for unsubscribe —
        // some mints reject ambiguous combinations.
        val params = tree["params"]?.jsonObject
        assertNotNull(params)
        // kotlinx.serialization defaults to omitting nulls; verify that.
        assertNull(params["kind"], "kind should be omitted on unsubscribe")
        assertNull(params["filters"], "filters should be omitted on unsubscribe")
        assertEquals("sub-1", params["subId"]?.jsonPrimitive?.content)
    }

    @Test
    fun mintQuoteNotificationDeserializes() {
        val raw =
            """
            {
              "jsonrpc": "2.0",
              "method": "subscribe",
              "params": {
                "subId": "sub-1",
                "payload": {
                  "quote": "quote-xyz",
                  "request": "lnbc100n1pj...",
                  "state": "PAID"
                }
              }
            }
            """.trimIndent()
        val notif = json.decodeFromString(WsNotification.serializer(), raw)
        assertEquals("subscribe", notif.method)
        assertEquals("sub-1", notif.params.subId)
        val payload = notif.params.payload.jsonObject
        assertEquals("quote-xyz", payload["quote"]?.jsonPrimitive?.content)
        assertEquals("PAID", payload["state"]?.jsonPrimitive?.content)
    }

    @Test
    fun proofStateNotificationDeserializes() {
        val raw =
            """
            {
              "jsonrpc": "2.0",
              "method": "subscribe",
              "params": {
                "subId": "sub-2",
                "payload": {
                  "Y": "02abc...",
                  "state": "SPENT",
                  "witness": "{\"signatures\":[\"abc\"]}"
                }
              }
            }
            """.trimIndent()
        val notif = json.decodeFromString(WsNotification.serializer(), raw)
        val proofState =
            json.decodeFromJsonElement(
                ProofStateNotificationDto.serializer(),
                notif.params.payload,
            )
        assertEquals("02abc...", proofState.y)
        assertEquals("SPENT", proofState.state)
        assertEquals("{\"signatures\":[\"abc\"]}", proofState.witness)
    }

    @Test
    fun responseWithoutErrorRoundTrips() {
        val raw =
            """{"jsonrpc":"2.0","result":{"status":"OK","subId":"sub-1"},"id":0}"""
        val resp = json.decodeFromString(WsResponse.serializer(), raw)
        assertEquals(0L, resp.id)
        assertNull(resp.error)
        val result = resp.result?.jsonObject
        assertNotNull(result)
        assertEquals("OK", result["status"]?.jsonPrimitive?.contentOrNull)
    }

    @Test
    fun responseWithErrorRoundTrips() {
        val raw =
            """{"jsonrpc":"2.0","error":{"code":-32600,"message":"Invalid request"},"id":7}"""
        val resp = json.decodeFromString(WsResponse.serializer(), raw)
        assertEquals(7L, resp.id)
        assertNull(resp.result)
        assertEquals(-32600, resp.error?.code)
        assertEquals("Invalid request", resp.error?.message)
    }
}
