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
package com.vitorpamplona.quartz.buzz.slSendLater

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduledSendEventTest {
    private val author = NostrSignerInternal(KeyPair())

    private suspend fun seal(t: EventTemplate<ScheduledSendEvent>): ScheduledSendEvent {
        val signed: Event = author.sign(t.createdAt, t.kind, t.tags, t.content)
        return ScheduledSendEvent(signed.id, signed.pubKey, signed.createdAt, signed.tags, signed.content, signed.sig)
    }

    @Test
    fun instructionCarriesTheSignedMessageAndOnlyItsTags() =
        runTest {
            val t = 1_770_000_000L
            val message: ChatEvent = author.sign(ChatEvent.build("later", createdAt = t) { add(arrayOf("h", "chan")) })
            val sendId = ScheduledSendEvent.newSendId()
            val event = seal(ScheduledSendEvent.build(message, sendId, generation = 1, createdAt = t - 100))

            assertEquals(30360, event.kind)
            assertTrue(Regex("^[0-9a-f]{32}$").matches(sendId))
            assertEquals(sendId, event.sendId())
            assertEquals(t, event.notBefore())
            assertEquals(1L, event.generation())
            assertFalse(event.isCancel())
            // NIP-SL: d, not_before, generation once each, at most one alt, nothing else.
            assertEquals(listOf("alt", "d", "generation", "not_before"), event.tags.map { it[0] }.sorted())
            val inner = assertNotNull(event.message())
            assertEquals(message.id, inner.id)
            assertTrue(inner.verify())
            // The content is exactly the seven NIP-01 members.
            val members = (Json.parseToJsonElement(event.content) as JsonObject).keys
            assertEquals(setOf("id", "pubkey", "created_at", "kind", "tags", "content", "sig"), members)
            assertEquals("${author.pubKey}:$sendId", event.statusAddressD())
        }

    @Test
    fun cancelIsEmptyWithNoNotBefore() =
        runTest {
            val event = seal(ScheduledSendEvent.buildCancel("a".repeat(32), generation = 2))
            assertTrue(event.isCancel())
            assertNull(event.notBefore())
            assertNull(event.message())
            assertEquals(2L, event.generation())
            assertEquals(listOf("alt", "d", "generation"), event.tags.map { it[0] }.sorted())
        }

    @Test
    fun statusReadsItsFields() {
        val author = "b".repeat(64)
        val status =
            ScheduledSendStatusEvent(
                "0".repeat(64),
                "c".repeat(64),
                1,
                arrayOf(
                    arrayOf("d", "$author:${"a".repeat(32)}"),
                    arrayOf("p", author),
                    arrayOf("status", "sent"),
                    arrayOf("generation", "2"),
                    arrayOf("e", "e".repeat(64)),
                    arrayOf("expiration", "9"),
                ),
                "",
                "0".repeat(128),
            )
        assertEquals(author, status.author())
        assertEquals("a".repeat(32), status.sendId())
        assertTrue(status.isSent())
        assertEquals(2L, status.generation())
        assertEquals("e".repeat(64), status.messageId())
        assertNull(status.reason())
    }

    @Test
    fun builtStatusParsesBackWithEveryField() =
        runTest {
            val relay = NostrSignerInternal(KeyPair())
            val sendId = "a".repeat(32)
            val sent = ScheduledSendStatusEvent.build(author.pubKey, sendId, ScheduledSendStatusEvent.STATUS_SENT, 2, messageId = "e".repeat(64), expiresAt = 9)
            val signed: Event = relay.sign(sent.createdAt, sent.kind, sent.tags, sent.content)
            val status = assertIs<ScheduledSendStatusEvent>(EventFactory.create<Event>(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig))
            assertTrue(status.verify())
            assertEquals("${author.pubKey}:$sendId", status.dTag())
            assertEquals(author.pubKey, status.author())
            assertEquals(sendId, status.sendId())
            assertTrue(status.isSent())
            assertEquals(2L, status.generation())
            assertEquals("e".repeat(64), status.messageId())
            assertNull(status.reason())
            assertEquals(listOf("d", "e", "expiration", "generation", "p", "status"), status.tags.map { it[0] }.sorted())

            val failed = ScheduledSendStatusEvent.build(author.pubKey, sendId, ScheduledSendStatusEvent.STATUS_FAILED, 3, reason = "rejected")
            val signedFailed: Event = relay.sign(failed.createdAt, failed.kind, failed.tags, failed.content)
            val failedStatus = assertIs<ScheduledSendStatusEvent>(EventFactory.create<Event>(signedFailed.id, signedFailed.pubKey, signedFailed.createdAt, signedFailed.kind, signedFailed.tags, signedFailed.content, signedFailed.sig))
            assertFalse(failedStatus.isSent())
            assertEquals(ScheduledSendStatusEvent.STATUS_FAILED, failedStatus.status())
            assertEquals("rejected", failedStatus.reason())
            assertNull(failedStatus.messageId())
        }

    private val buzzNip11 =
        """
        {"name":"buzz","self":"${"d".repeat(64)}","supported_extensions":["nip-er","nip-sl","buzz-live-mentions"],
         "send_later":{"v":1,"accepting":true,"kinds":[9],"limitation":{"max_not_before_delta":10368000,"max_pending":100,
         "release_window":900,"text_retention":604800,"status_retention":2592000,"max_content_len":393216}}}
        """.trimIndent()

    @Test
    fun descriptorFromBuzzNip11() {
        val d = assertNotNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11)))
        assertEquals("d".repeat(64), d.relayKey)
        assertTrue(d.accepting)
        assertEquals(listOf(9), d.kinds)
        assertEquals(100, d.maxPending)
        assertEquals(900L, d.releaseWindow)
        assertTrue(d.accepts(1_000, 1_000))
        assertTrue(d.accepts(950, 1_000))
        assertFalse(d.accepts(900, 1_000))
        assertFalse(d.accepts(1_000 + 10_368_001, 1_000))
    }

    @Test
    fun descriptorIsAbsentWithoutTheExtensionOrSelfOrV1() {
        assertNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"nip-sl\",", ""))))
        assertNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"self\":\"${"d".repeat(64)}\",", ""))))
        assertNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"v\":1", "\"v\":2"))))
        assertNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"accepting\":true", "\"accepting\":\"yes\""))))
        assertNull(SendLaterDescriptor.from(Nip11RelayInformation.fromJson(buzzNip11.replace("\"max_pending\":100,", ""))))
    }
}
