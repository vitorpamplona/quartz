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
package com.vitorpamplona.quartz.nipB7Blossom.server

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class BlossomAuthVerifierTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val hash = "b1674191a88ec5cdd733e4240a81803105dc412d6c6708d53ab94fc248f4f553"
    private val other = "a".repeat(64)
    private val now = 1_800_000_000L
    private val verifier = BlossomAuthVerifier("files.example.com", now = { now })

    private suspend fun upload(
        servers: List<String> = emptyList(),
        createdAt: Long = now - 10,
        expiration: Long = now + 600,
    ) = BlossomAuthorizationEvent.createUploadAuth(hash, 10, "Upload", signer, servers, createdAt, expiration)

    private fun reason(result: BlossomAuthVerifier.Result) = assertIs<BlossomAuthVerifier.Result.Malformed>(result).reason

    @Test
    fun acceptsBothBase64Forms() =
        runTest {
            val token = upload()
            val plain = verifier.verify(token.toAuthorizationHeader(), "upload", hash)
            assertEquals(signer.pubKey, assertIs<BlossomAuthVerifier.Result.Verified>(plain).pubkey)

            val url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(token.toJson().encodeToByteArray())
            assertIs<BlossomAuthVerifier.Result.Verified>(verifier.verify("Nostr $url", "upload", hash))
        }

    @Test
    fun refusesEachBrokenRule() =
        runTest {
            assertEquals(BlossomAuthVerifier.Result.Missing, verifier.verify(null, "upload", hash))
            assertTrue(reason(verifier.verify("Bearer x", "upload", hash)).contains("Nostr"))
            assertTrue(reason(verifier.verify(upload(createdAt = now + 3600).toAuthorizationHeader(), "upload", hash)).contains("future"))
            assertTrue(reason(verifier.verify(upload(expiration = now - 1).toAuthorizationHeader(), "upload", hash)).contains("expired"))
            assertTrue(reason(verifier.verify(upload().toAuthorizationHeader(), "delete", hash)).contains("'upload', not 'delete'"))
            assertTrue(reason(verifier.verify(upload(listOf("https://other.example.com")).toAuthorizationHeader(), "upload", hash)).contains("another server"))
            assertTrue(reason(verifier.verify(upload().toAuthorizationHeader(), "upload", other)).contains("blob"))
        }

    @Test
    fun scopedToThisServerOrUnscopedPasses() =
        runTest {
            assertIs<BlossomAuthVerifier.Result.Verified>(verifier.verify(upload(listOf("https://files.example.com")).toAuthorizationHeader(), "upload", hash))
            // An endpoint with no blob (a legacy PUT /upload before the body is hashed) skips the x check.
            assertIs<BlossomAuthVerifier.Result.Verified>(verifier.verify(upload().toAuthorizationHeader(), "upload", null))
        }

    @Test
    fun anyOfTheServersDomainsPassesAndOneAddedLaterCounts() =
        runTest {
            val domains = mutableListOf("203.0.113.7")
            val many = BlossomAuthVerifier({ domains.toList() }, now = { now })
            val toDomain = upload(listOf("https://files.owner.example")).toAuthorizationHeader()
            assertTrue(reason(many.verify(toDomain, "upload", hash)).contains("another server"))
            domains += "files.owner.example"
            assertIs<BlossomAuthVerifier.Result.Verified>(many.verify(toDomain, "upload", hash))
            assertIs<BlossomAuthVerifier.Result.Verified>(many.verify(upload(listOf("https://203.0.113.7")).toAuthorizationHeader(), "upload", hash))
        }

    @Test
    fun refusesAForgedSignature() =
        runTest {
            val token = upload()
            val forged = token.toJson().replace(token.sig, "0".repeat(128))
            val header = "Nostr " + Base64.encode(forged.encodeToByteArray())
            assertEquals("bad signature", reason(verifier.verify(header, "upload", hash)))
        }
}
