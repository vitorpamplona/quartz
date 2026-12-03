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
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Nip5fJsonTest {
    @Test
    fun parsesTheSpecExamples() {
        val signer = assertIs<Nip5fSignerHello>(Nip5fJson.parse("""{"name":"example","supported_methods":["get_public_key","sign_event","nip44_encrypt","nip44_decrypt","ping","disconnect"]}"""))
        assertEquals("example", signer.name)
        assertEquals(Nip5f.REQUIRED_METHODS.toSet(), signer.supportedMethods.toSet())

        val hello = assertIs<Nip5fClientHello>(Nip5fJson.parse("""{"client":"ngit","url":"https://ngit.dev"}"""))
        assertEquals("ngit", hello.client)
        assertNull(hello.secret)

        val secretOnly = assertIs<Nip5fClientHello>(Nip5fJson.parse("""{"client":"ngit","secret":"abc"}"""))
        assertEquals("abc", secretOnly.secret)

        val request = assertIs<Nip5fRequest>(Nip5fJson.parse("""{"id":"1","method":"get_public_key","params":[[{"type":"sign_event","kind":1617}]]}"""))
        assertEquals("1", request.id)
        assertEquals(listOf(Nip5fPermission("sign_event", 1617)), request.params[0].permissionsOrNull())

        val response = assertIs<Nip5fResponse>(Nip5fJson.parse("""{"id":"1","result":"pk","secret":"s","error":null}"""))
        assertEquals("pk", response.result?.stringOrNull())
        assertEquals("s", response.secret)
        assertNull(response.error)

        val error = assertIs<Nip5fResponse>(Nip5fJson.parse("""{"id":"1","result":null,"error":{"code":5,"message":"user declined"}}"""))
        assertNull(error.result)
        assertEquals(Nip5fError(5, "user declined"), error.error)
    }

    @Test
    fun readsAnyKeyOrderWhitespaceAndEscapes() {
        val request = assertIs<Nip5fRequest>(Nip5fJson.parse(""" { "params" : [ "a\"b\u00e9" , 7 , null ] , "method" : "x" , "id" : 42 } """))
        assertEquals("42", request.id, "a numeric id reads as its text")
        assertEquals("x", request.method)
        assertEquals("a\"b\u00e9", request.params[0].stringOrNull())
        assertNull(request.params[1].stringOrNull())
        assertTrue(request.params[2].isNull)
        assertEquals("[\"a\\\"b\\u00e9\",7,null]", request.params.toString().replace(", ", ","), "params keep their text")

        val noParams = assertIs<Nip5fRequest>(Nip5fJson.parse("""{"id":"1","method":"ping","params":null}"""))
        assertEquals(emptyList(), noParams.params)
        assertEquals(emptyList(), assertIs<Nip5fRequest>(Nip5fJson.parse("""{"id":"1","method":"ping"}""")).params)
        assertEquals(true, assertIs<Nip5fResponse>(Nip5fJson.parse("""{"id":"2","result":true,"error":null}""")).result?.booleanOrNull())
    }

    @Test
    fun rejectsWhatIsNotAMessage() {
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("not json"))
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("[1,2]"))
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"id":"1","method":"ping"} trailing"""))
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"id":"1","method":"ping","""))
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse(""))
        assertEquals(null, assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"method":"ping"}""")).id)
        assertEquals("7", assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"id":"7","method":"ping","params":{}}""")).id)
        assertEquals("8", assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"id":"8","method":1}""")).id)
    }

    @Test
    fun writesResponsesWithNullFields() {
        val line = Nip5fJson.write(Nip5fResponse("2", Nip5fValue.JSON_TRUE, null))
        assertEquals("""{"id":"2","result":true,"error":null}""", line)
        val err = Nip5fJson.write(Nip5fResponse(null, null, Nip5fError.invalidRequest("x")))
        assertEquals("""{"id":null,"result":null,"error":{"code":1,"message":"x"}}""", err)
        val request = Nip5fJson.write(Nip5fRequest("3", "nip44_encrypt", listOf(Nip5fValue.string("a\nb"), Nip5fValue.ofJson(" [1, {\"k\": 2}] "))))
        assertEquals("""{"id":"3","method":"nip44_encrypt","params":["a\nb",[1, {"k": 2}]]}""", request)
        assertEquals("""{"client":"c","secret":"s"}""", Nip5fJson.write(Nip5fClientHello(client = "c", secret = "s")))
        assertEquals("{}", Nip5fJson.write(Nip5fClientHello()))
    }

    @Test
    fun everyMessageRoundTrips() {
        val messages =
            listOf(
                Nip5fSignerHello("s", Nip5f.REQUIRED_METHODS),
                Nip5fClientHello("c", "https://u", "https://i", "sec"),
                Nip5fRequest("1", "get_public_key", listOf(Nip5fValue.permissions(listOf(Nip5fPermission("sign_event", 1), Nip5fPermission("nip44_encrypt"))))),
                Nip5fResponse("1", Nip5fValue.string("pk"), null, "sec"),
                Nip5fResponse("2", null, Nip5fError.declined("no")),
            )
        messages.forEach { assertEquals(it, Nip5fJson.parse(Nip5fJson.write(it))) }
    }

    @Test
    fun templatesMustHaveExactlyTheFourFields() {
        val ok = Nip5fValue.template(1700000000, 1617, arrayOf(arrayOf("t", "x"), emptyArray()), "hi \u2603 \"q\"").template().getOrThrow()
        assertEquals(1617, ok.kind)
        assertEquals("x", ok.tags[0][1])
        assertEquals(0, ok.tags[1].size)
        assertEquals("hi \u2603 \"q\"", ok.content)

        fun fails(json: String) = assertTrue(Nip5fValue.ofJson(json).template().isFailure, json)
        fails("""{"kind":1,"content":"","tags":[],"created_at":1,"pubkey":"aa"}""")
        fails("\"{\\\"kind\\\":1}\"")
        fails("""{"kind":"1","content":"","tags":[],"created_at":1}""")
        fails("""{"kind":1.5,"content":"","tags":[],"created_at":1}""")
        fails("""{"kind":70000,"content":"","tags":[],"created_at":1}""")
        fails("""{"kind":1,"content":"","tags":[],"created_at":-1}""")
        fails("""{"kind":1,"content":null,"tags":[],"created_at":1}""")
        fails("""{"kind":1,"content":"","tags":[["p",1]],"created_at":1}""")
        fails("""{"kind":1,"content":"","tags":["p"],"created_at":1}""")
        fails("""{"kind":1,"content":"","tags":{},"created_at":1}""")
        fails("""{"kind":1,"content":"","tags":[]}""")
        assertEquals(
            "each tag value must be a string",
            Nip5fValue
                .ofJson("""{"kind":1,"content":"","tags":[["p",1],"x"],"created_at":1}""")
                .template()
                .exceptionOrNull()
                ?.message,
            "the first problem is the one reported",
        )
    }

    @Test
    fun permissionsAreTypedObjects() {
        assertEquals(listOf(Nip5fPermission("nip44_encrypt", null)), Nip5fValue.ofJson("""[{"type":"nip44_encrypt","kind":null,"x":[1]}]""").permissionsOrNull())
        assertNull(Nip5fValue.ofJson("""[{"type":"sign_event","kind":"1"}]""").permissionsOrNull())
        assertNull(Nip5fValue.ofJson("""[{"kind":1}]""").permissionsOrNull())
        assertNull(Nip5fValue.ofJson(""""sign_event"""").permissionsOrNull())
        assertEquals(emptyList(), Nip5fValue.ofJson("[]").permissionsOrNull())
    }

    @Test
    fun aSignedEventGoesOutAndComesBackWhole() {
        val event = runBlocking { NostrSignerInternal(KeyPair()).sign<Event>(1700000000, 1, arrayOf(arrayOf("p", "a".repeat(64))), "caf\u00e9 \ud83d\ude00 \n \"x\"") }
        val line = Nip5fJson.write(Nip5fResponse("9", Nip5fValue.event(event), null))
        val back = assertIs<Nip5fResponse>(Nip5fJson.parse(line)).result!!.eventOrNull()!!
        assertEquals(event.toJson(), back.toJson())
        assertTrue(back.verify())
        assertNull(Nip5fValue.string("x").eventOrNull())
    }

    @Test
    fun pubKeysAreLowercaseHexOnly() {
        assertTrue(Nip5f.isPubKey("a".repeat(64)))
        assertEquals(false, Nip5f.isPubKey("A".repeat(64)))
        assertEquals(false, Nip5f.isPubKey("npub1" + "a".repeat(59)))
    }

    @Test
    fun socketPathHonoursTheEnvVar() {
        assertEquals("/home/u/.local/share/nostr/signer.sock", Nip5f.socketPath("/home/u"))
        assertEquals("/run/x.sock", Nip5f.socketPath("/home/u") { if (it == Nip5f.SOCKET_ENV_VAR) "/run/x.sock" else null })
        assertEquals("C:\\Users\\u\\.local\\share\\nostr\\signer.sock", Nip5f.socketPath("C:\\Users\\u"))
    }
}
