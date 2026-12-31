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
package com.vitorpamplona.quartz.nip01Core.metadata

import com.vitorpamplona.quartz.nip01Core.metadata.tags.PaymentPreference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** An Open Markets merchant's payment preference, in the tag and where clients put it instead. */
class PaymentPreferenceTest {
    private fun profile(
        content: String,
        vararg tags: Array<String>,
    ) = MetadataEvent("11".repeat(32), "22".repeat(32), 1L, arrayOf(*tags), content, "00".repeat(64))

    @Test
    fun readsTheTagThenTheJson() {
        assertEquals(PaymentPreference.LUD16, profile("{}", arrayOf("payment_preference", "lud16")).paymentPreference())
        assertEquals(PaymentPreference.ECASH, profile("""{"payment_preference":"ecash"}""").paymentPreference())
        assertEquals(PaymentPreference.ECASH, profile("""{"payment_preference":"lud16"}""", arrayOf("payment_preference", "ecash")).paymentPreference())
        val unknown = profile("""{"payment_preference":"lightning"}""")
        assertEquals(PaymentPreference.MANUAL, unknown.paymentPreference())
        assertEquals("lightning", unknown.paymentPreferenceCode())
    }

    @Test
    fun anythingElseIsManual() {
        for (json in listOf("", "{}", "not json", "[]", """{"payment_preference":""}""", """{"payment_preference":7}""", """{"payment_preference":{"a":1}}""")) {
            assertEquals(PaymentPreference.MANUAL, profile(json).paymentPreference(), json)
            assertNull(profile(json).paymentPreferenceCode(), json)
        }
        assertEquals(PaymentPreference.MANUAL, profile("{}", arrayOf("payment_preference")).paymentPreference())
    }

    @Test
    fun writingItKeepsTheRest() {
        val before = profile("""{"name":"Ada","payment_preference":"lightning","x":1}""", arrayOf("name", "Ada"), arrayOf("payment_preference", "manual"))
        val set = MetadataEvent.updatePaymentPreference(before, PaymentPreference.LUD16)
        val after = profile(set.content, *set.tags)
        assertEquals(PaymentPreference.LUD16, after.paymentPreference())
        assertEquals(1, set.tags.count { it[0] == "payment_preference" })
        assertTrue(""""payment_preference":"lud16"""" in set.content && """"x":1""" in set.content)
        assertTrue(set.tags.any { it.contentEquals(arrayOf("name", "Ada")) })

        val removed = MetadataEvent.updatePaymentPreference(after, null)
        assertNull(profile(removed.content, *removed.tags).paymentPreferenceCode())
        assertFalse("payment_preference" in MetadataEvent.updatePaymentPreference(profile("""{"name":"Ada"}"""), PaymentPreference.ECASH).content)
    }

    @Test
    fun readsTheFieldHoweverItIsSpelled() {
        assertEquals("ecash", profile("""{"payment\u005fpreference":"ecash"}""").paymentPreferenceCode())
        assertNull(profile("""{"about":"my payment_preference is \u0065cash"}""").paymentPreferenceCode())
        assertNull(profile("""{"name":"Ada"}""").paymentPreferenceCode())
    }
}
