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
package com.vitorpamplona.quartz.nip01Core.kite

import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fInvalidMessage
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fJson
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

/**
 * Every truncated document fails as malformed input. Kotlin/JS doesn't bounds-check string
 * reads, so a read past the end only fails there if the reader checks for the end itself.
 */
class KiteReaderTruncationTest {
    private val id = "0a5b8e8f2b4b0a6b1f0b64e5d0e9a8f7c6b5a4f3e2d1c0b9a8f7e6d5c4b3a291"
    private val pubkey = "79be667ef9dcbbac55a06295ce870b07029bfcdb2dce28d959f2815b16f81798"
    private val sig = "908a15e46fb4d8675bab026fc230a0e3542bfade63da02d542fb78b2a8513fcd0092619a2c8c1221e581946e0191f2af505dfdf8657a414dbca329186f009262"

    private val event =
        """{"id":"$id","pubkey":"$pubkey","created_at":1700000000,"kind":1,""" +
            """"tags":[["e","abc","wss://relay.example","root"],["p","déf",null,1]],"content":"h\"i\\u0041","sig":"$sig","x":[{"y":[1,2.5e3]}]}"""

    private fun prefixes(json: String) = (0 until json.length).map { json.substring(0, it) }

    @Test
    fun truncatedEventsFail() {
        for (p in prefixes(event)) assertFailsWith<IllegalArgumentException>(p) { KiteReader.readEvent(p) }
        for (p in prefixes(event)) assertFailsWith<IllegalArgumentException>(p) { KiteReader.readRumor(p) }
    }

    @Test
    fun truncatedFramesFail() {
        for (p in prefixes("""["EVENT","sub",$event]""")) assertFailsWith<IllegalArgumentException>(p) { KiteReader.readMessage(p) }
        for (p in prefixes("""["REQ","sub",{"kinds":[1],"#e":["$id"],"limit":5}]""")) {
            assertFailsWith<IllegalArgumentException>(p) { KiteReader.readCommand(p) }
        }
    }

    @Test
    fun truncatedNip5fLinesAreInvalid() {
        val lines =
            listOf(
                """{"name":"example","supported_methods":["get_public_key","sign_event"]}""",
                """{"id":"1","method":"sign_event","params":[$event]}""",
                """{"id":"1","result":"abc","error":null}""",
            )
        for (line in lines) {
            for (p in prefixes(line)) assertIs<Nip5fInvalidMessage>(Nip5fJson.parse(p), p)
        }
    }
}
