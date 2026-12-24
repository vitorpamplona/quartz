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
package com.vitorpamplona.quartz.nip01Core.signers

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.tags.AnonTag
import com.vitorpamplona.quartz.utils.nsecToKeyPair
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * [NostrSignerSync.sign] of an unsigned private zap request signs it as a private zap, as
 * [NostrSignerSync.signPrivateZapRequest] does: the default of [PrivateZapAutoSign], which only an
 * app's R8 rules turn off.
 */
class PrivateZapAutoSignTest {
    private val signer = NostrSignerSync("nsec10g0wheggqn9dawlc0yuv6adnat6n09anr7eyykevw2dm8xa5fffs0wsdsr".nsecToKeyPair())

    private val template =
        EventTemplate<ZapRequestEvent>(
            1_700_000_000L,
            ZapRequestEvent.KIND,
            arrayOf(
                arrayOf("e", "a".repeat(64)),
                arrayOf("p", "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"),
                arrayOf("relays", "wss://relay.example.com/"),
                AnonTag.assemblePrivate(),
            ),
            "secret",
        )

    @Test
    fun signsPrivateZapsByDefault() = assertTrue(PrivateZapAutoSign.signsPrivateZaps())

    @Test
    fun signOfAnUnsignedPrivateZapIsWhatTheExplicitEntrySigns() {
        assertTrue(signer.isUnsignedPrivateZapEvent(template.kind, template.tags))
        val viaSign: Event = signer.sign(template)
        val explicit: Event = signer.signPrivateZapRequest(template)

        for (signed in listOf(viaSign, explicit)) {
            val zap = signed as ZapRequestEvent
            assertTrue(zap.isPrivateZap())
            assertNotEquals(signer.pubKey, zap.pubKey, "a private zap is signed by a key derived for it")
            assertEquals("", zap.content, "its message travels encrypted")
            assertEquals("secret", signer.decryptZapEvent(zap).content)
        }
        // The same derived key signs both.
        assertEquals(viaSign.pubKey, explicit.pubKey)
    }
}
