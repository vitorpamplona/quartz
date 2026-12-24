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
package com.vitorpamplona.quartz.nip46RemoteSigner.kite

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.kite.KiteWriter
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestGetPublicKey
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestGetRelays
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestInvalid
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestLogout
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip04Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Decrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestNip44Encrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestPing
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSwitchRelays
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponse
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseAck
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseDecrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseEncrypt
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseError
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseGetRelays
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponsePong
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponsePublicKey
import com.vitorpamplona.quartz.nip46RemoteSigner.ReadWrite
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * [OptimizedJsonMapper.toJson] writes every NIP-46 request and response as `KiteWriter.toJson`'s
 * Bunker overloads do, char for char: the field order, the `params` array, the absent `result`
 * and `error`, and the escaping of ids, methods, params, results and errors. That is what lets
 * those overloads go in 3.0.0. Each message is also pinned to the JSON written out by hand.
 */
class KiteBunkerWriteTest {
    private val pk = "a".repeat(64)

    /** Every escape class Kite knows: `"`, `\`, the short forms, other control chars, DEL, U+2028, `/`, non-ASCII, a pair and a lone surrogate. */
    private val tricky = "q\"b\\s/ \b\u000c\n\r\t\u0001\u001f\u007f\u2028\u00e9\uD83D\uDE00" + Char(0xD800) + "x"

    /** [tricky] as a JSON string body. */
    private val trickyJson = "q\\\"b\\\\s/ \\b\\f\\n\\r\\t\\u0001\\u001f\u007f\u2028\u00e9\uD83D\uDE00\\ud800x"

    private val event =
        Event(
            id = "e".repeat(64),
            pubKey = pk,
            createdAt = 1,
            kind = 1,
            tags = arrayOf(arrayOf("t", "x")),
            content = "hi \"there\"",
            sig = "f".repeat(128),
        )

    private val requests: List<Pair<BunkerRequest, String>> =
        listOf(
            BunkerRequestConnect("c1", pk, "s\"e\\c", "sign_event:1,nip44_encrypt") to
                """{"id":"c1","method":"connect","params":["$pk","s\"e\\c","sign_event:1,nip44_encrypt"]}""",
            BunkerRequestConnect("c2", pk) to
                """{"id":"c2","method":"connect","params":["$pk"]}""",
            BunkerRequestConnect("c3", pk, clientMetadata = BunkerClientMetadata(name = "Amy \"A\"", url = "https://a.example/x")) to
                """{"id":"c3","method":"connect","params":["$pk","","","{\"name\":\"Amy \\\"A\\\"\",\"url\":\"https://a.example/x\"}"]}""",
            BunkerRequestSign("s1", EventTemplate(1700000000, 1, arrayOf(arrayOf("t", "x")), "hi\n")) to
                """{"id":"s1","method":"sign_event","params":["{\"created_at\":1700000000,\"kind\":1,\"tags\":[[\"t\",\"x\"]],\"content\":\"hi\\n\"}"]}""",
            BunkerRequestGetPublicKey("g1") to """{"id":"g1","method":"get_public_key","params":[]}""",
            BunkerRequestGetRelays("g2") to """{"id":"g2","method":"get_relays","params":[]}""",
            BunkerRequestLogout("l1") to """{"id":"l1","method":"logout","params":[]}""",
            BunkerRequestPing("p1") to """{"id":"p1","method":"ping","params":[]}""",
            BunkerRequestSwitchRelays("w1") to """{"id":"w1","method":"switch_relays","params":[]}""",
            BunkerRequestNip04Encrypt("e4", pk, tricky) to """{"id":"e4","method":"nip04_encrypt","params":["$pk","$trickyJson"]}""",
            BunkerRequestNip04Decrypt("d4", pk, "Zm9v?iv=YmFy") to """{"id":"d4","method":"nip04_decrypt","params":["$pk","Zm9v?iv=YmFy"]}""",
            BunkerRequestNip44Encrypt("e44", pk, tricky) to """{"id":"e44","method":"nip44_encrypt","params":["$pk","$trickyJson"]}""",
            BunkerRequestNip44Decrypt("d44", pk, "AgAAA+/=") to """{"id":"d44","method":"nip44_decrypt","params":["$pk","AgAAA+/="]}""",
            BunkerRequestInvalid("i1", "sign_event", arrayOf("{not json"), "bad template") to
                """{"id":"i1","method":"sign_event","params":["{not json"]}""",
            BunkerRequest("u1", "some_future_method", arrayOf(tricky, "")) to
                """{"id":"u1","method":"some_future_method","params":["$trickyJson",""]}""",
            BunkerRequest(tricky, tricky) to """{"id":"$trickyJson","method":"$trickyJson","params":[]}""",
        )

    private val responses: List<Pair<BunkerResponse, String>> =
        listOf(
            BunkerResponseAck("a1") to """{"id":"a1","result":"ack"}""",
            BunkerResponsePong("p1") to """{"id":"p1","result":"pong"}""",
            BunkerResponsePublicKey("k1", pk) to """{"id":"k1","result":"$pk"}""",
            BunkerResponseError("x1", tricky) to """{"id":"x1","error":"$trickyJson"}""",
            BunkerResponseDecrypt("d1", tricky) to """{"id":"d1","result":"$trickyJson"}""",
            BunkerResponseEncrypt("e1", "AgAAA+/=") to """{"id":"e1","result":"AgAAA+/="}""",
            BunkerResponseEvent("ev1", event) to
                """{"id":"ev1","result":"{\"id\":\"${"e".repeat(64)}\",\"pubkey\":\"$pk\",\"created_at\":1,\"kind\":1,\"tags\":[[\"t\",\"x\"]],\"content\":\"hi \\\"there\\\"\",\"sig\":\"${"f".repeat(128)}\"}"}""",
            BunkerResponseGetRelays("r1", mapOf("wss://r.example/" to ReadWrite(read = true, write = false))) to
                """{"id":"r1","result":"{\"wss://r.example/\":{\"read\":true,\"write\":false}}"}""",
            BunkerResponse("au1", BunkerResponse.RESULT_AUTH_URL, "https://signer.example/auth?x=1&y=\"2\"") to
                """{"id":"au1","result":"auth_url","error":"https://signer.example/auth?x=1&y=\"2\""}""",
            BunkerResponse("n1", null, null) to """{"id":"n1"}""",
            BunkerResponse("n2", "", null) to """{"id":"n2","result":""}""",
            BunkerResponse(tricky, tricky, tricky) to """{"id":"$trickyJson","result":"$trickyJson","error":"$trickyJson"}""",
        )

    @Test
    fun requestsWriteTheSameThroughTheMapper() {
        for ((request, json) in requests) {
            val label = request::class.simpleName
            assertEquals(json, OptimizedJsonMapper.toJson(request), label)
            @Suppress("DEPRECATION") // the overload this test retires, until 3.0.0 removes it
            val viaKite = KiteWriter.toJson(request)
            assertEquals(json, viaKite, label)
        }
    }

    @Test
    fun responsesWriteTheSameThroughTheMapper() {
        for ((response, json) in responses) {
            val label = response::class.simpleName
            assertEquals(json, OptimizedJsonMapper.toJson(response), label)
            @Suppress("DEPRECATION") // the overload this test retires, until 3.0.0 removes it
            val viaKite = KiteWriter.toJson(response)
            assertEquals(json, viaKite, label)
        }
    }
}
