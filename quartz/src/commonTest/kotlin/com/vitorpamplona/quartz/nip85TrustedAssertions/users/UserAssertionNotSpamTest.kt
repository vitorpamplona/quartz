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
package com.vitorpamplona.quartz.nip85TrustedAssertions.users

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.tags.NotSpamTag
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserAssertionNotSpamTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val target = "e88a691e98d9987c964521dff60025f60700378a4879180dcbbb4a5027850411"

    private suspend fun UserAssertionEvent.privately() = privateTags(signer)!!

    @Test
    fun theMarkIsOnlyInTheEncryptedContent() =
        runTest {
            val card = UserAssertionEvent.create(target, signer = signer, privateInitializer = { notSpam() })

            assertTrue(card.privately().isNotSpam())
            assertFalse(card.tags.isNotSpam())
            assertTrue(card.tags.none { it[0] == NotSpamTag.TAG_NAME })
        }

    @Test
    fun markingAndClearingKeepTheNickname() =
        runTest {
            val card = UserAssertionEvent.create(target, petName = "Bob", summary = "from work", signer = signer)

            val marked = signer.sign(UserAssertionEvent.updateNotSpam(card, true, signer))
            assertTrue(marked.privately().isNotSpam())
            assertEquals("Bob", marked.privately().petName())
            assertEquals("from work", marked.privately().summary())
            assertEquals(target, marked.aboutUser())

            val again = signer.sign(UserAssertionEvent.updateNotSpam(marked, true, signer))
            assertEquals(1, again.privately().count { it[0] == NotSpamTag.TAG_NAME })

            val cleared = signer.sign(UserAssertionEvent.updateNotSpam(again, false, signer))
            assertFalse(cleared.privately().isNotSpam())
            assertEquals("Bob", cleared.privately().petName())
        }

    @Test
    fun renamingKeepsTheMark() =
        runTest {
            val card = UserAssertionEvent.create(target, petName = "Bob", signer = signer, privateInitializer = { notSpam() })
            val renamed = signer.sign(UserAssertionEvent.updatePetNameAndSummary(card, petName = null, signer = signer))

            assertTrue(renamed.privately().isNotSpam())
        }
}
