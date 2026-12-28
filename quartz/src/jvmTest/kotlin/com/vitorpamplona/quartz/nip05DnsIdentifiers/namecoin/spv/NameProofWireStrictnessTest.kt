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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin.spv

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class NameProofWireStrictnessTest {
    @Test
    fun nameIndexScriptHashUsesCanonicalOneByteLengthBoundaries() {
        for (size in listOf(75, 76, 255)) {
            val identifier = ByteArray(size) { index -> ('a'.code + index % 26).toByte() }
            val expectedNamePush =
                if (identifier.size <= 75) {
                    byteArrayOf(identifier.size.toByte()) + identifier
                } else {
                    byteArrayOf(0x4c, identifier.size.toByte()) + identifier
                }
            val expectedScript = byteArrayOf(0x53) + expectedNamePush + byteArrayOf(0, 0x6d, 0x75, 0x6a)
            val expectedHash =
                MessageDigest
                    .getInstance("SHA-256")
                    .digest(expectedScript)
                    .reversedArray()
                    .joinToString("") { "%02x".format(it) }

            assertEquals(expectedHash, NameProofWire.scriptHash(identifier), "name length $size")
        }
        assertFailsWith<NameProofException> {
            NameProofWire.scriptHash(ByteArray(256))
        }
    }

    @Test
    fun rejectsDuplicateKeysAtEveryProofObjectLevel() {
        val duplicates =
            listOf(
                """{"id":2,"id":2,"result":{"$SCRIPT_HASH":[]}}""",
                """{"id":2,"\u0069d":2,"result":{"$SCRIPT_HASH":[]}}""",
                """{"id":2,"result":{"$SCRIPT_HASH":[],"$SCRIPT_HASH":[]}}""",
                proofResponse("""{"height":1,"height":1,"tx":"00","tx_merkle":{"merkle":[],"pos":0}}"""),
                proofResponse("""{"height":1,"tx":"00","tx_merkle":{"merkle":[],"pos":0,"pos":0}}"""),
                proofResponse(
                    """{"height":1,"tx":"00","tx_merkle":{"merkle":[],"pos":0},"header":{"header":"$HEADER","branch":[],"root":"$ROOT","root":"$ROOT"}}""",
                ),
            )

        duplicates.forEach { raw ->
            assertFailsWith<NameProofException>(raw) {
                NameProofWire.parseProofResponse(raw, expectedId = 2, requestedScriptHash = SCRIPT_HASH)
            }
        }
        assertFailsWith<NameProofException> {
            NameProofWire.parseVersionResponse("""{"id":1,"id":1,"result":["ElectrumX","1.4.3"]}""", expectedId = 1)
        }
    }

    @Test
    fun acceptsValidCheckpointShapeAfterStrictPrepass() {
        val entry =
            """{"height":1,"tx":"00","tx_merkle":{"merkle":[],"pos":0},"header":{"header":"$HEADER","branch":[],"root":"$ROOT"}}"""

        assertTrue(
            NameProofWire
                .parseProofResponse(proofResponse(entry), 2, SCRIPT_HASH)
                .single()
                .checkpointHeader!!
                .contentEquals(HEADER.hexToBytes()),
        )
    }

    @Test
    fun enforcesEntryTransactionAndMerkleWorkBoundaries() {
        fun entry(
            height: Int,
            tx: String = "00",
            merkle: String = "",
        ) = """{"height":$height,"tx":"$tx","tx_merkle":{"merkle":[$merkle],"pos":0}}"""

        val exactEntries = (NameProofVerifier.MAX_PROOF_ENTRIES downTo 1).joinToString(",") { entry(it) }
        assertEquals(
            NameProofVerifier.MAX_PROOF_ENTRIES,
            NameProofWire.parseProofResponse(proofResponseEntries(exactEntries), 2, SCRIPT_HASH).size,
        )
        val excessiveEntries = (NameProofVerifier.MAX_PROOF_ENTRIES + 1 downTo 1).joinToString(",") { entry(it) }
        assertFailsWith<NameProofException> {
            NameProofWire.parseProofResponse(proofResponseEntries(excessiveEntries), 2, SCRIPT_HASH)
        }

        val exactTransaction = "00".repeat(1_000_000)
        assertEquals(
            1_000_000,
            NameProofWire
                .parseProofResponse(proofResponse(entry(1, exactTransaction)), 2, SCRIPT_HASH)
                .single()
                .rawTransaction.size,
        )
        assertFailsWith<NameProofException> {
            NameProofWire.parseProofResponse(proofResponse(entry(1, "00".repeat(1_000_001))), 2, SCRIPT_HASH)
        }

        val hash = "\"0000000000000000000000000000000000000000000000000000000000000000\""
        val exactMerkle = (1..30).joinToString(",") { hash }
        assertEquals(
            30,
            NameProofWire
                .parseProofResponse(proofResponse(entry(1, merkle = exactMerkle)), 2, SCRIPT_HASH)
                .single()
                .merkleBranch.size,
        )
        val excessiveMerkle = (1..31).joinToString(",") { hash }
        assertFailsWith<NameProofException> {
            NameProofWire.parseProofResponse(proofResponse(entry(1, merkle = excessiveMerkle)), 2, SCRIPT_HASH)
        }
    }

    private fun proofResponse(entry: String): String = proofResponseEntries(entry)

    private fun proofResponseEntries(entries: String): String = """{"id":2,"result":{"$SCRIPT_HASH":[$entries]}}"""

    private fun String.hexToBytes(): ByteArray = ByteArray(length / 2) { substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private companion object {
        val SCRIPT_HASH = "00".repeat(32)
        val HEADER = "00".repeat(80)
        val ROOT = "00".repeat(32)
    }
}
