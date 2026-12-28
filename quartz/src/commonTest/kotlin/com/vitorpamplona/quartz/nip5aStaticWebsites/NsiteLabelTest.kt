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
package com.vitorpamplona.quartz.nip5aStaticWebsites

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NsiteLabelTest {
    private val npub = "npub10phxfsms72rhafrklqdyhempujs9h67nye0p67qe424dyvcx0dkqgvap0e"
    private val max = "f".repeat(64)
    private val maxB36 = "6dp5qcb22im238nr3wvp0ic7q99w035jmy2iw7i6n43d37jtof"

    @Test
    fun base36IsAlwaysFiftyDigitsAndReversible() {
        assertEquals("0".repeat(50), NsiteLabel.keyToBase36("0".repeat(64)))
        assertEquals("0".repeat(48) + "10", NsiteLabel.keyToBase36("0".repeat(62) + "24"))
        assertEquals(maxB36, NsiteLabel.keyToBase36(max))
        for (key in listOf("0".repeat(64), "0".repeat(63) + "1", max, "7e7e9c42a91bfef19fa929e5fda1b72e0ebc1a4c1141673e2794234d86addf4e")) {
            assertEquals(key, NsiteLabel.base36ToKeyOrNull(NsiteLabel.keyToBase36(key)))
        }
    }

    @Test
    fun moreThan256BitsIsNoKey() {
        assertNull(NsiteLabel.base36ToKeyOrNull(maxB36.dropLast(1) + "g"))
        assertNull(NsiteLabel.base36ToKeyOrNull("z".repeat(50)))
        assertNull(NsiteLabel.base36ToKeyOrNull("0".repeat(49)))
        assertNull(NsiteLabel.base36ToKeyOrNull("0".repeat(49) + "-"))
    }

    @Test
    fun readsTheThreeKindsOfLabel() {
        val root = assertIs<NsiteLabel.Root>(NsiteLabel.parseOrNull(npub))
        assertEquals(npub, root.encode())

        val named = assertIs<NsiteLabel.Named>(NsiteLabel.parseOrNull(maxB36.uppercase() + "my-blog"))
        assertEquals(max, named.pubKey)
        assertEquals("my-blog", named.dTag)
        assertEquals(maxB36 + "my-blog", named.encode())

        val snapshot = assertIs<NsiteLabel.Snapshot>(NsiteLabel.parseOrNull("v$maxB36"))
        assertEquals(max, snapshot.eventId)
        assertEquals("v$maxB36", snapshot.encode())
    }

    @Test
    fun anythingElseIsNoSite() {
        for (label in listOf("", "www", maxB36, maxB36 + "blog-", maxB36 + "a_b", maxB36 + "a".repeat(14), "z".repeat(50) + "blog", "npub1xyz", "$npub.example")) {
            assertNull(NsiteLabel.parseOrNull(label), label)
        }
        assertTrue(NsiteLabel.isValidDTag("a".repeat(13)))
        assertFailsWith<IllegalArgumentException> { NsiteLabel.Named(max, "Blog") }
    }
}
