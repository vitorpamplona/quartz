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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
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
        assertEquals(listOf(Nip5fPermission("sign_event", 1617)), Nip5fJson.parsePermissions(request.params[0]))

        val response = assertIs<Nip5fResponse>(Nip5fJson.parse("""{"id":"1","result":"pk","secret":"s","error":null}"""))
        assertEquals("pk", response.result?.jsonPrimitive?.content)
        assertEquals("s", response.secret)
        assertNull(response.error)

        val error = assertIs<Nip5fResponse>(Nip5fJson.parse("""{"id":"1","result":null,"error":{"code":5,"message":"user declined"}}"""))
        assertNull(error.result)
        assertEquals(Nip5fError(5, "user declined"), error.error)
    }

    @Test
    fun rejectsWhatIsNotAMessage() {
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("not json"))
        assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("[1,2]"))
        assertEquals(null, assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"method":"ping"}""")).id)
        assertEquals("7", assertIs<Nip5fInvalidMessage>(Nip5fJson.parse("""{"id":"7","method":"ping","params":{}}""")).id)
    }

    @Test
    fun writesResponsesWithNullFields() {
        val line = Nip5fJson.write(Nip5fResponse("2", JsonPrimitive(true), null))
        assertEquals("""{"id":"2","result":true,"error":null}""", line)
        val err = Nip5fJson.write(Nip5fResponse(null, null, Nip5fError.invalidRequest("x")))
        assertEquals("""{"id":null,"result":null,"error":{"code":1,"message":"x"}}""", err)
    }

    @Test
    fun templatesMustHaveExactlyTheFourFields() {
        val ok = Nip5fJson.parseTemplate(Nip5fJson.template(1700000000, 1617, arrayOf(arrayOf("t", "x")), "hi")).getOrThrow()
        assertEquals(1617, ok.kind)
        assertEquals("x", ok.tags[0][1])

        val withPubKey = Json.parseToJsonElement("""{"kind":1,"content":"","tags":[],"created_at":1,"pubkey":"aa"}""")
        assertTrue(Nip5fJson.parseTemplate(withPubKey).isFailure)
        assertTrue(Nip5fJson.parseTemplate(JsonPrimitive("""{"kind":1,"content":"","tags":[],"created_at":1}""")).isFailure)
        val stringKind = Json.parseToJsonElement("""{"kind":"1","content":"","tags":[],"created_at":1}""")
        assertTrue(Nip5fJson.parseTemplate(stringKind).isFailure)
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
