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
package com.vitorpamplona.quartz.nip46RemoteSigner.kotlinSerialization

import com.vitorpamplona.quartz.kinds.KindRegistry
import com.vitorpamplona.quartz.kinds.SignerKindModule
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.kotlinSerialization.KotlinSerializationMapper
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerClientMetadata
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerMessage
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestConnect
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequestSign
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponse
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseAck
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponseError
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponsePublicKey
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * NIP-46's messages through [KotlinSerializationMapper], the kotlinx.serialization path, for each
 * type it reads and writes ([BunkerMessage], [BunkerRequest], [BunkerResponse]): every read and
 * write agrees with [OptimizedJsonMapper] (Kite), and a value written and read back is the same
 * message. The corpus is `BunkerJsonPinnedTest`'s, whose pins record Kite's outcomes.
 */
class BunkerKotlinSerializationTest {
    private fun describe(m: BunkerMessage): String =
        when (m) {
            is BunkerRequest -> "${m::class.simpleName}|${m.id}|${m.method}|${m.params.joinToString("\u00A6")}"
            is BunkerResponse -> "${m::class.simpleName}|${m.id}|${m.result}|${m.error}"
            else -> "?"
        }

    private fun <T> attempt(block: () -> T): T? =
        try {
            block()
        } catch (_: Exception) {
            null
        }

    private val pk = "a".repeat(64)
    private val template = """{"kind":1,"content":"hi","tags":[["t","x"]],"created_at":1700000000}"""

    private val requests =
        listOf(
            """{"id":"1","method":"connect","params":["$pk","secret","sign_event:1,nip44_encrypt"]}""",
            """{"id":"2","method":"sign_event","params":["${template.replace("\"", "\\\"")}"]}""",
            """{"id":"3","method":"get_public_key","params":[]}""",
            """{"id":"4","method":"get_relays"}""",
            """{"id":"5","method":"ping","params":[]}""",
            """{"id":"6","method":"logout","params":[]}""",
            """{"id":"7","method":"nip04_encrypt","params":["$pk","plain text \n with \"quotes\""]}""",
            """{"id":"8","method":"nip04_decrypt","params":["$pk","Zm9v?iv=YmFy"]}""",
            """{"id":"9","method":"nip44_encrypt","params":["$pk","x"]}""",
            """{"id":"10","method":"nip44_decrypt","params":["$pk","AgAAA"]}""",
            """{"id":"11","method":"switch_relays","params":[]}""",
            """{"id":"12","method":"some_future_method","params":["a",1,true,null,1.5]}""",
            """{"id":"13","method":"sign_event","params":[{"kind": 1, "content" : "x", "tags": [ ["a", "b"] ]}]}""",
            """{"id":"14","method":"sign_event","params":"not an array"}""",
            """{"id":"15","method":"sign_event","params":[["nested", ["array"]]]}""",
            """{"id":"16","method":"sign_event"}""",
            """{"id":17,"method":"ping"}""",
            """{"method":"ping","id":"18","extra":{"x":[1,2]}}""",
            """ {"id" : "19", "method" : "connect", "params" : [ "$pk" ] } """,
            """{"id":"20","method":"sign_event","params":["{not json"]}""",
        )

    private val responses =
        listOf(
            """{"id":"1","result":"ack"}""",
            """{"id":"2","result":"pong"}""",
            """{"id":"3","result":"$pk"}""",
            """{"id":"4","result":"auth_url","error":"https://signer.example/auth?x=1"}""",
            """{"id":"5","error":"denied"}""",
            """{"id":"6","result":"some text"}""",
            """{"id":"7","result":"${("{\"id\":\"" + "e".repeat(64) + "\",\"pubkey\":\"" + pk + "\",\"created_at\":1,\"kind\":1,\"tags\":[],\"content\":\"\",\"sig\":\"" + "f".repeat(128) + "\"}").replace("\"", "\\\"")}"}""",
            """{"id":"8","result":"{\"wss://r.example/\":{\"read\":true,\"write\":true}}"}""",
            """{"id":"9","result":"{broken"}""",
            """{"id":"10","result":""}""",
            """{"id":"11"}""",
            """{"id":"12","result":5}""",
            """{"id":"13","result":true,"error":false}""",
            """{"id":"14","result":"ack","error":"also an error"}""",
            """{"id":"15","result":"$pk","error":null}""",
            """{"id":"16","result":null,"error":"nope"}""",
        )

    private val broken =
        listOf(
            "",
            "{",
            "[]",
            "\"x\"",
            """{"id":"1","method":"ping",}""",
            """{"id":"1","method":"ping"""",
            """{"method":"ping"}""",
            """{"result":"ack"}""",
            """{"id":null,"result":"ack"}""",
            """{"id":"4","method":null}""",
        )

    /** `quartz-signer` installs its codecs itself; the mappers in `quartz-core` no longer name them. */
    @Test
    fun theSignerModuleRegistersEachCodec() {
        assertTrue(KindRegistry.modules.any { it is SignerKindModule }, "SignerKindModule is not installed")
        assertSame(BunkerMessageKSerializer, KindRegistry.jsonCodec(BunkerMessage::class)?.serializer)
        assertSame(BunkerRequestKSerializer, KindRegistry.jsonCodec(BunkerRequest::class)?.serializer)
        assertSame(BunkerResponseKSerializer, KindRegistry.jsonCodec(BunkerResponse::class)?.serializer)
    }

    @Test
    fun readsAgreeWithKite() {
        for (s in requests) {
            val kite = describe(OptimizedJsonMapper.fromJsonTo<BunkerRequest>(s))
            assertEquals(kite, describe(KotlinSerializationMapper.fromJsonTo<BunkerRequest>(s)), "request: $s")
            assertEquals(kite, describe(KotlinSerializationMapper.fromJsonTo<BunkerMessage>(s)), "message: $s")
        }
        for (s in responses) {
            val kite = describe(OptimizedJsonMapper.fromJsonTo<BunkerResponse>(s))
            assertEquals(kite, describe(KotlinSerializationMapper.fromJsonTo<BunkerResponse>(s)), "response: $s")
            assertEquals(kite, describe(KotlinSerializationMapper.fromJsonTo<BunkerMessage>(s)), "message: $s")
        }
    }

    @Test
    fun readsTypeTheMessage() {
        assertEquals("BunkerRequestConnect|1|connect|$pk\u00A6secret\u00A6sign_event:1,nip44_encrypt", describe(KotlinSerializationMapper.fromJsonTo<BunkerMessage>(requests[0])))
        assertEquals("BunkerRequestPing|5|ping|", describe(KotlinSerializationMapper.fromJsonTo<BunkerRequest>(requests[4])))
        assertEquals("BunkerRequest|12|some_future_method|a\u00A61\u00A6true\u00A6null\u00A61.5", describe(KotlinSerializationMapper.fromJsonTo<BunkerRequest>(requests[11])))
        assertEquals("BunkerRequestInvalid|16|sign_event|", describe(KotlinSerializationMapper.fromJsonTo<BunkerRequest>(requests[15])))
        assertEquals("BunkerResponseAck|1|ack|null", describe(KotlinSerializationMapper.fromJsonTo<BunkerResponse>(responses[0])))
        assertEquals("BunkerResponsePublicKey|3|$pk|null", describe(KotlinSerializationMapper.fromJsonTo<BunkerMessage>(responses[2])))
        assertEquals("BunkerResponse|4|auth_url|https://signer.example/auth?x=1", describe(KotlinSerializationMapper.fromJsonTo<BunkerResponse>(responses[3])))
        assertEquals("BunkerResponseError|5|null|denied", describe(KotlinSerializationMapper.fromJsonTo<BunkerResponse>(responses[4])))
        assertEquals("BunkerResponseEvent", KotlinSerializationMapper.fromJsonTo<BunkerResponse>(responses[6])::class.simpleName)
        assertEquals("BunkerResponseGetRelays", KotlinSerializationMapper.fromJsonTo<BunkerMessage>(responses[7])::class.simpleName)
    }

    @Test
    fun malformedMessagesAreRejected() {
        for (s in broken) {
            if (attempt { KotlinSerializationMapper.fromJsonTo<BunkerMessage>(s) } != null) fail("accepted as a message: $s")
            if (attempt { OptimizedJsonMapper.fromJsonTo<BunkerMessage>(s) } != null) fail("Kite accepted: $s")
        }
    }

    private fun values(): List<BunkerMessage> =
        requests.map { OptimizedJsonMapper.fromJsonTo<BunkerRequest>(it) } +
            responses.map { OptimizedJsonMapper.fromJsonTo<BunkerResponse>(it) } +
            listOf(
                BunkerResponse("x", null, null),
                BunkerResponse("y", null, "e\n\"r\""),
                BunkerRequest("z", "m\u0001", arrayOf("", "\u2028", "\uD83D\uDE00")),
                BunkerRequestConnect("c", pk, "s", "sign_event:1", BunkerClientMetadata("App", "https://app.example", null)),
                BunkerRequestSign("s", EventTemplate<Event>(1700000000, 1, arrayOf(arrayOf("t", "x")), "hi")),
                BunkerResponseAck("a"),
                BunkerResponseError("e", "denied"),
                BunkerResponsePublicKey("p", pk),
            )

    @Test
    fun writesAgreeWithKite() {
        for (v in values()) {
            assertEquals(OptimizedJsonMapper.toJson(v), KotlinSerializationMapper.toJson(v), describe(v))
        }
    }

    @Test
    fun writtenMessagesReadBackTheSame() {
        for (v in values()) {
            val json = KotlinSerializationMapper.toJson(v)
            assertEquals(describe(OptimizedJsonMapper.fromJsonTo<BunkerMessage>(json)), describe(KotlinSerializationMapper.fromJsonTo<BunkerMessage>(json)), json)
            when (v) {
                is BunkerRequest -> assertEquals(describe(OptimizedJsonMapper.fromJsonTo<BunkerRequest>(json)), describe(KotlinSerializationMapper.fromJsonTo<BunkerRequest>(json)), json)
                is BunkerResponse -> assertEquals(describe(OptimizedJsonMapper.fromJsonTo<BunkerResponse>(json)), describe(KotlinSerializationMapper.fromJsonTo<BunkerResponse>(json)), json)
            }
        }
    }

    /** Moved from `KotlinSerializationMapperTest`, which `quartz-nips` runs without these codecs. */
    @Test
    fun aRequestCrossesBetweenTheMappers() {
        val req = BunkerRequest("id1", "sign_event", arrayOf("{\"created_at\":1234,\"kind\":1,\"tags\":[],\"content\":\"This is an unsigned event.\"}"))
        val fromKite = KotlinSerializationMapper.fromJsonTo<BunkerRequest>(OptimizedJsonMapper.toJson(req))
        assertEquals(req.id, fromKite.id)
        assertEquals(req.method, fromKite.method)
        assertContentEquals(req.params, fromKite.params)

        val fromKotlinx = OptimizedJsonMapper.fromJsonTo<BunkerRequest>(KotlinSerializationMapper.toJson(req))
        assertEquals(req.id, fromKotlinx.id)
        assertEquals(req.method, fromKotlinx.method)
        assertContentEquals(req.params, fromKotlinx.params)
    }

    private class OtherBunkerMessage : BunkerMessage()

    @Test
    fun aMessageNeitherRequestNorResponseIsNotWritten() {
        assertFailsWith<IllegalArgumentException> { KotlinSerializationMapper.toJson(OtherBunkerMessage()) }
        assertFailsWith<IllegalArgumentException> { OptimizedJsonMapper.toJson(OtherBunkerMessage()) }
    }
}
