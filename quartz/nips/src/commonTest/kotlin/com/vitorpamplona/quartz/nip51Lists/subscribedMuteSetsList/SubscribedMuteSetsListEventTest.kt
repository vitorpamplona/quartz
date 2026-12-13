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
package com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.diff.ContentChange
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubscribedMuteSetsListEventTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val curator = "c".repeat(64)
    private val anotherCurator = "d".repeat(64)

    private val spam = muteSet(curator, "k3x9q2", "wss://relay.example.com")
    private val scams = muteSet(anotherCurator, "f8m2ab", "wss://nos.lol")
    private val slurs = muteSet(curator, "p0q1r2", null)

    private fun muteSet(
        pubKey: String,
        dTag: String,
        relay: String?,
    ) = AddressBookmark(Address(MuteSetEvent.KIND, pubKey, dTag), RelayUrlNormalizer.normalizeHintOrNull(relay))

    /** Each entry as its address id and relay hint, which is what a subscription is. */
    private fun List<AddressBookmark>?.entries() = this?.map { it.address.toValue() to it.relayHint?.url }

    private fun assertTags(
        actual: TagArray?,
        vararg expected: Array<String>,
    ) = assertEquals(expected.map { it.toList() }, assertNotNull(actual).map { it.toList() })

    @Test
    fun kindIsTheListKindAndTheAddressHasAnEmptyD() {
        assertEquals(10026, SubscribedMuteSetsListEvent.KIND)
        assertEquals("10026:$curator:", SubscribedMuteSetsListEvent.createAddress(curator).toValue())
    }

    @Test
    fun aPrivateSubscriptionParsesBackThroughEventFactory() =
        runTest {
            val created = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer)

            val parsed = EventFactory.create<Event>(created.id, created.pubKey, created.createdAt, created.kind, created.tags, created.content, created.sig)
            assertIs<SubscribedMuteSetsListEvent>(parsed)
            assertTrue(parsed.verify())
            assertTrue(parsed.tags.isEmpty())
            assertEquals(listOf("30029:$curator:k3x9q2" to "wss://relay.example.com/"), parsed.privateSubscribedMuteSets(signer).entries())

            val roundTrip = assertIs<SubscribedMuteSetsListEvent>(Event.fromJson(created.toJson()))
            assertEquals(parsed.privateSubscribedMuteSets(signer).entries(), roundTrip.privateSubscribedMuteSets(signer).entries())
        }

    @Test
    fun aPublicSubscriptionParsesBackThroughEventFactory() =
        runTest {
            val created = SubscribedMuteSetsListEvent.create(spam, isPrivate = false, signer = signer)

            val parsed = EventFactory.create<Event>(created.id, created.pubKey, created.createdAt, created.kind, created.tags, created.content, created.sig)
            assertIs<SubscribedMuteSetsListEvent>(parsed)
            assertTags(parsed.tags, arrayOf("a", "30029:$curator:k3x9q2", "wss://relay.example.com/"))
            assertEquals(listOf(spam.address.toValue() to "wss://relay.example.com/"), parsed.publicSubscribedMuteSets().entries())
            assertEquals(emptyList(), parsed.privateSubscribedMuteSets(signer).entries())
        }

    @Test
    fun addingASecondSubscriptionKeepsTheFirst() =
        runTest {
            val first = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer)
            val second = SubscribedMuteSetsListEvent.add(first, scams, isPrivate = true, signer = signer)

            assertEquals(listOf(spam, scams).entries(), second.privateSubscribedMuteSets(signer).entries())
            assertTrue(second.tags.isEmpty())
        }

    @Test
    fun addingAnAddressThatIsAlreadyThereKeepsOneWithTheNewHint() =
        runTest {
            val moved = muteSet(curator, "k3x9q2", "wss://relay.moved.com")

            val private = SubscribedMuteSetsListEvent.create(privateMuteSets = listOf(spam, scams), signer = signer)
            val privateAgain = SubscribedMuteSetsListEvent.add(private, moved, isPrivate = true, signer = signer)
            assertEquals(listOf(scams, moved).entries(), privateAgain.privateSubscribedMuteSets(signer).entries())

            val public = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(spam, scams), signer = signer)
            val publicAgain = SubscribedMuteSetsListEvent.add(public, moved, isPrivate = false, signer = signer)
            assertEquals(listOf(scams, moved).entries(), publicAgain.publicSubscribedMuteSets().entries())
        }

    @Test
    fun removeLeavesEveryOtherEntryPublicAndPrivateInPlace() =
        runTest {
            val list =
                SubscribedMuteSetsListEvent.create(
                    publicMuteSets = listOf(slurs, spam),
                    privateMuteSets = listOf(scams, spam, slurs),
                    signer = signer,
                )

            val removed = SubscribedMuteSetsListEvent.remove(list, spam.address, signer)

            assertEquals(listOf(slurs).entries(), removed.publicSubscribedMuteSets().entries())
            assertEquals(listOf(scams, slurs).entries(), removed.privateSubscribedMuteSets(signer).entries())
        }

    @Test
    fun pointersToOtherKindsAreCarriedForwardButAreNotSubscriptions() =
        runTest {
            val followSet = arrayOf("a", "30000:$curator:friends", "wss://relay.example.com/")
            val interestSet = arrayOf("a", "30015:$curator:cooking")
            val list =
                SubscribedMuteSetsListEvent.resign(
                    tags = arrayOf(interestSet),
                    privateTags = arrayOf(followSet, spam.toTagArray(), interestSet),
                    signer = signer,
                )

            assertEquals(listOf(spam).entries(), list.privateSubscribedMuteSets(signer).entries())
            assertTrue(list.publicSubscribedMuteSets().isEmpty())
            assertEquals(setOf(spam.address), assertNotNull(list.privateTags(signer)).subscribedMuteSetsSet())

            val added = SubscribedMuteSetsListEvent.add(list, scams, isPrivate = true, signer = signer)
            assertTags(added.privateTags(signer), followSet, spam.toTagArray(), interestSet, scams.toTagArray())
            assertTags(added.tags, interestSet)

            val removed = SubscribedMuteSetsListEvent.remove(added, spam.address, signer)
            assertTags(removed.privateTags(signer), followSet, interestSet, scams.toTagArray())
            assertTags(removed.tags, interestSet)
            assertEquals(listOf(scams).entries(), removed.privateSubscribedMuteSets(signer).entries())
        }

    @Test
    fun unknownTagsSurviveAddAndRemove() =
        runTest {
            val unknownPublic = arrayOf("client", "some other app")
            val unknownPrivate = arrayOf("note", "private remark", "extra")
            val list =
                SubscribedMuteSetsListEvent.resign(
                    tags = arrayOf(unknownPublic, slurs.toTagArray()),
                    privateTags = arrayOf(unknownPrivate, spam.toTagArray()),
                    signer = signer,
                )

            val added = SubscribedMuteSetsListEvent.add(list, scams, isPrivate = true, signer = signer)
            assertTags(added.tags, unknownPublic, slurs.toTagArray())
            assertTags(added.privateTags(signer), unknownPrivate, spam.toTagArray(), scams.toTagArray())

            val addedPublic = SubscribedMuteSetsListEvent.add(added, scams, isPrivate = false, signer = signer)
            assertTags(addedPublic.tags, unknownPublic, slurs.toTagArray(), scams.toTagArray())
            assertEquals(added.content, addedPublic.content)

            val removed = SubscribedMuteSetsListEvent.remove(addedPublic, scams.address, signer)
            assertTags(removed.tags, unknownPublic, slurs.toTagArray())
            assertTags(removed.privateTags(signer), unknownPrivate, spam.toTagArray())
        }

    @Test
    fun anotherKeyCannotReadThePrivateEntries() =
        runTest {
            val list = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer)

            assertNull(list.privateSubscribedMuteSets(stranger))
            // Not even by forcing the decryption: it is NIP-44 between the author and themselves.
            assertFailsWith<SignerExceptions.CouldNotPerformException> { PrivateTagsInContent.decrypt(list.content, stranger, list.pubKey) }
        }

    @Test
    fun editsRefuseToDropPrivateEntriesTheyCannotRead() =
        runTest {
            val list = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer)

            assertFailsWith<SignerExceptions.UnauthorizedDecryptionException> {
                SubscribedMuteSetsListEvent.add(list, scams, isPrivate = true, signer = stranger)
            }
            assertFailsWith<SignerExceptions.UnauthorizedDecryptionException> {
                SubscribedMuteSetsListEvent.remove(list, spam.address, stranger)
            }
        }

    @Test
    fun editsPassOnTheSignersOwnRefusalAndSignNothing() =
        runTest {
            val list = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer)
            val refusing = RefusingSigner(signer)

            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> {
                SubscribedMuteSetsListEvent.add(list, scams, isPrivate = true, signer = refusing)
            }
            assertFailsWith<SignerExceptions.ManuallyUnauthorizedException> {
                SubscribedMuteSetsListEvent.remove(list, spam.address, refusing)
            }
            assertEquals(0, refusing.signed)
        }

    @Test
    fun editsAreStampedAfterTheVersionTheyEdit() =
        runTest {
            val now = TimeUtils.now()
            // Same second as now, and a version whose clock ran an hour ahead.
            listOf(now, now + 3600).forEach { earlierAt ->
                val earlier = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer, createdAt = earlierAt)
                listOf(
                    SubscribedMuteSetsListEvent.add(earlier, scams, isPrivate = true, signer = signer),
                    SubscribedMuteSetsListEvent.add(earlier, scams, isPrivate = false, signer = signer),
                    SubscribedMuteSetsListEvent.remove(earlier, spam.address, signer),
                ).forEach { assertTrue(it.createdAt > earlierAt, "edit of a list at $earlierAt stamped ${it.createdAt}") }
            }
            val ahead = SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer, createdAt = now + 3600)
            assertEquals(now + 3601, SubscribedMuteSetsListEvent.remove(ahead, spam.address, signer).createdAt)
            // create() has no earlier version: it is stamped now.
            assertTrue(SubscribedMuteSetsListEvent.create(spam, isPrivate = true, signer = signer).createdAt >= now)
        }

    @Test
    fun removeFromAListWithNoPrivatePartNeedsNoDecryption() =
        runTest {
            // Another client may write the list with public tags and an empty content.
            val list = SubscribedMuteSetsListEvent.resign(content = "", tags = arrayOf(spam.toTagArray(), scams.toTagArray()), signer = signer)

            val removed = SubscribedMuteSetsListEvent.remove(list, spam.address, signer)

            assertEquals(listOf(scams).entries(), removed.publicSubscribedMuteSets().entries())
            assertEquals("", removed.content)
        }

    @Test
    fun theAddressHasAnEmptyDEvenWithAStrayDTag() =
        runTest {
            val list = SubscribedMuteSetsListEvent.resign(content = "", tags = arrayOf(arrayOf("d", "stray"), spam.toTagArray()), signer = signer)

            assertEquals("", list.dTag())
            assertEquals("10026:${signer.pubKey}:", list.address().toValue())
            assertEquals(SubscribedMuteSetsListEvent.createAddress(signer.pubKey), list.address())
        }

    @Test
    fun diffFromReportsAddedAndRemovedPublicEntries() =
        runTest {
            val older = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(spam, slurs), signer = signer)
            val newer = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(slurs, scams), signer = signer)

            val diff = assertNotNull(newer.diffFrom(older))
            assertEquals(listOf(scams.address), diff.muteSets.added.map { it.address })
            assertEquals(listOf(spam.address), diff.muteSets.removed.map { it.address })
            // No private entries on either side: an empty private part is written as empty content.
            assertEquals(ContentChange.NONE, diff.privateItems)
            assertTrue(diff.removesData())

            val othersList = SubscribedMuteSetsListEvent.create(publicMuteSets = listOf(spam), signer = stranger)
            assertNull(newer.diffFrom(othersList))
        }

    /** The author's own key, but the user refuses every decryption, as a NIP-55 or NIP-46 signer may. */
    private class RefusingSigner(
        private val inner: NostrSignerInternal,
    ) : NostrSigner(inner.pubKey) {
        var signed = 0

        override fun isWriteable() = true

        override suspend fun <T : Event> sign(
            createdAt: Long,
            kind: Int,
            tags: Array<Array<String>>,
            content: String,
        ): T {
            signed++
            return inner.sign(createdAt, kind, tags, content)
        }

        override suspend fun nip04Encrypt(
            plaintext: String,
            toPublicKey: String,
        ) = inner.nip04Encrypt(plaintext, toPublicKey)

        override suspend fun nip04Decrypt(
            ciphertext: String,
            fromPublicKey: String,
        ): String = throw SignerExceptions.ManuallyUnauthorizedException("refused")

        override suspend fun nip44Encrypt(
            plaintext: String,
            toPublicKey: String,
        ) = inner.nip44Encrypt(plaintext, toPublicKey)

        override suspend fun nip44Decrypt(
            ciphertext: String,
            fromPublicKey: String,
        ): String = throw SignerExceptions.ManuallyUnauthorizedException("refused")

        override suspend fun decryptZapEvent(event: ZapRequestEvent) = inner.decryptZapEvent(event)

        override suspend fun deriveKey(nonce: String) = inner.deriveKey(nonce)

        override suspend fun signPsbt(psbtHex: String) = inner.signPsbt(psbtHex)

        override fun hasForegroundSupport() = false
    }
}
