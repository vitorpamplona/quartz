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
package com.vitorpamplona.quartz.nip51Lists.muteSet

import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.utils.EventFactory
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MuteSetEventTest {
    private val pubKey = "a".repeat(64)

    /** An unsigned event of this kind, for checking accessors and edits without a signer. */
    private fun set(
        tags: TagArray,
        content: String = "",
        createdAt: Long = 1700000000L,
    ) = MuteSetEvent("0".repeat(64), pubKey, createdAt, tags, content, "1".repeat(128))

    private fun EventTemplate<MuteSetEvent>.asEvent() = set(tags, content, createdAt)

    private fun TagArray.asLists() = map { it.toList() }

    private fun TagArray.withoutMetadata() = remove { it[0] == "title" || it[0] == "description" }

    private val pTag = arrayOf("p", "b".repeat(64), "wss://relay.example.com")
    private val tTag = arrayOf("t", "airdrop")
    private val eTag = arrayOf("e", "c".repeat(64))
    private val imageTag = arrayOf("image", "https://example.com/spam.png")
    private val unknownTag = arrayOf("x-unknown", "value", "extra")

    /** A set carrying every tag this class does not read, interleaved with the ones it does. */
    private val mixed =
        arrayOf(
            arrayOf("d", "k3x9q2"),
            arrayOf("title", "Crypto giveaway spam"),
            pTag,
            arrayOf("word", "claim-airdrop.xyz"),
            tTag,
            arrayOf("description", "Links and phrases from the airdrop spam waves."),
            eTag,
            arrayOf("word", "dm me to double your sats"),
            imageTag,
            unknownTag,
        )

    @Test
    fun buildSignSerializeAndParseBack() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val template =
                MuteSetEvent.build(
                    title = "Crypto giveaway spam",
                    description = "Links and phrases from the airdrop spam waves.",
                    words = listOf("claim-airdrop.xyz", "dm me to double your sats"),
                    dTag = "k3x9q2",
                )
            val signed = signer.sign(template)

            val parsed = EventFactory.create<Event>(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig)
            assertIs<MuteSetEvent>(parsed)

            val roundTrip = Event.fromJson(signed.toJson())
            assertIs<MuteSetEvent>(roundTrip)
            assertTrue(roundTrip.verify())
            assertEquals(MuteSetEvent.KIND, roundTrip.kind)
            assertEquals("k3x9q2", roundTrip.dTag())
            assertEquals("Crypto giveaway spam", roundTrip.title())
            assertEquals("Links and phrases from the airdrop spam waves.", roundTrip.description())
            assertEquals(listOf("claim-airdrop.xyz", "dm me to double your sats"), roundTrip.words())
            assertEquals("", roundTrip.content)
        }

    @Test
    fun buildWritesRepeatedWordsOnceAndSkipsEmptyMetadata() {
        val template = MuteSetEvent.build(title = "", words = listOf("spam", "spam", ""), dTag = "d1")

        assertEquals(listOf(listOf("d", "d1"), listOf("word", "spam")), template.tags.asLists())
    }

    @Test
    fun buildDefaultsToARandomDTag() {
        val first = MuteSetEvent.build().asEvent().dTag()
        val second = MuteSetEvent.build().asEvent().dTag()

        assertTrue(first.isNotEmpty())
        assertTrue(first != second)
    }

    @Test
    fun aSetWithNoTitleAndNoDescriptionParses() {
        val event = Event.fromJson("""{"id":"${"0".repeat(64)}","pubkey":"$pubKey","created_at":1700000000,"kind":${MuteSetEvent.KIND},"tags":[["d","plain"],["word","spam"]],"content":"","sig":"${"1".repeat(128)}"}""")

        assertIs<MuteSetEvent>(event)
        assertNull(event.title())
        assertNull(event.description())
        assertEquals(listOf("spam"), event.words())
        assertEquals("", event.indexableContent())
    }

    @Test
    fun wordsIgnoresAWordTagWithAnEmptyValue() {
        val event = set(arrayOf(arrayOf("d", "x"), arrayOf("word", ""), arrayOf("word"), arrayOf("word", "spam")))

        assertEquals(listOf("spam"), event.words())
    }

    @Test
    fun addWordKeepsEveryTagInOrderAndAppendsTheWord() {
        val earlier = set(mixed, content = "carried")
        val template = MuteSetEvent.addWord(earlier, "free-btc-giveaway.top", createdAt = 1700000100L)

        assertEquals(MuteSetEvent.KIND, template.kind)
        assertEquals(1700000100L, template.createdAt)
        assertEquals("carried", template.content)
        assertEquals((mixed + arrayOf(arrayOf("word", "free-btc-giveaway.top"))).asLists(), template.tags.asLists())
    }

    @Test
    fun addWordThatIsAlreadyThereLeavesOneCopy() {
        val earlier = set(mixed)
        val template = MuteSetEvent.addWord(earlier, "claim-airdrop.xyz")

        assertEquals(mixed.asLists(), template.tags.asLists())
    }

    @Test
    fun addAnEmptyWordChangesNothing() {
        val template = MuteSetEvent.addWord(set(mixed, content = "carried"), "")

        assertEquals(mixed.asLists(), template.tags.asLists())
        assertEquals("carried", template.content)
    }

    @Test
    fun addAWordThatDiffersOnlyInCaseIsANewWord() {
        // Lowercasing is the client's rule; the event matches words exactly.
        val template = MuteSetEvent.addWord(set(mixed), "CLAIM-AIRDROP.XYZ")

        assertEquals(listOf("claim-airdrop.xyz", "dm me to double your sats", "CLAIM-AIRDROP.XYZ"), template.asEvent().words())
    }

    @Test
    fun removeWordRemovesEveryCopyAnotherClientWrote() {
        val earlier = set(arrayOf(arrayOf("d", "x"), arrayOf("word", "spam"), tTag, arrayOf("word", "spam"), arrayOf("word", "other")))
        val template = MuteSetEvent.removeWord(earlier, "spam")

        assertEquals(listOf(listOf("d", "x"), tTag.toList(), listOf("word", "other")), template.tags.asLists())
    }

    @Test
    fun removeWordLeavesEveryOtherTagInPlace() {
        val earlier = set(mixed, content = "carried")
        val template = MuteSetEvent.removeWord(earlier, "claim-airdrop.xyz")

        assertEquals(mixed.remove { it[0] == "word" && it[1] == "claim-airdrop.xyz" }.asLists(), template.tags.asLists())
        assertEquals(listOf("dm me to double your sats"), template.asEvent().words())
        assertEquals("carried", template.content)
    }

    @Test
    fun removeAWordThatIsNotThereChangesNothing() {
        assertEquals(mixed.asLists(), MuteSetEvent.removeWord(set(mixed), "absent").tags.asLists())
    }

    @Test
    fun updateMetadataReplacesTitleAndDescriptionAndKeepsEverythingElse() {
        val earlier = set(mixed, content = "carried")
        val template = MuteSetEvent.updateMetadata(earlier, title = "Airdrop spam", description = "Weekly.")

        assertEquals(
            mixed.withoutMetadata().asLists() + listOf(listOf("title", "Airdrop spam"), listOf("description", "Weekly.")),
            template.tags.asLists(),
        )
        assertEquals("Airdrop spam", template.asEvent().title())
        assertEquals("Weekly.", template.asEvent().description())
        assertEquals("carried", template.content)
    }

    @Test
    fun updateMetadataWithNullOrEmptyRemovesTheTags() {
        val updated = MuteSetEvent.updateMetadata(set(mixed), title = null, description = "").asEvent()

        assertNull(updated.title())
        assertNull(updated.description())
        assertEquals(mixed.withoutMetadata().asLists(), updated.tags.asLists())
    }

    @Test
    fun updateMetadataAddsTagsTheSetDidNotHave() {
        val updated = MuteSetEvent.updateMetadata(set(arrayOf(arrayOf("d", "x"))), title = "New", description = "Desc").asEvent()

        assertEquals("New", updated.title())
        assertEquals("Desc", updated.description())
    }

    @Test
    fun tagsThisClassDoesNotReadSurviveEveryEdit() {
        val carried = listOf(pTag, tTag, eTag, imageTag, unknownTag).map { it.toList() }
        val earlier = set(mixed)

        val edits =
            listOf(
                MuteSetEvent.addWord(earlier, "new-word"),
                MuteSetEvent.removeWord(earlier, "claim-airdrop.xyz"),
                MuteSetEvent.updateMetadata(earlier, title = "T", description = "D"),
            )

        edits.forEach { edit ->
            val kept = edit.tags.asLists().filter { it in carried }
            assertEquals(carried, kept)
        }
    }

    @Test
    fun anEditOfASignedSetParsesBackAsAMuteSet() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val original = signer.sign(MuteSetEvent.build(title = "Spam", words = listOf("a"), dTag = "same"))
            val edited = signer.sign(MuteSetEvent.addWord(original, "b"))

            assertIs<MuteSetEvent>(Event.fromJson(edited.toJson()))
            assertEquals(original.address(), edited.address())
            assertEquals(listOf("a", "b"), edited.words())
        }

    @Test
    fun theAddressIsKindPubkeyAndD() {
        val event = set(arrayOf(arrayOf("d", "k3x9q2")))

        assertEquals("${MuteSetEvent.KIND}:$pubKey:k3x9q2", event.addressTag())
        assertEquals(Address(MuteSetEvent.KIND, pubKey, "k3x9q2"), event.address())
        assertEquals(event.address(), MuteSetEvent.createAddress(pubKey, "k3x9q2"))
    }

    @Test
    fun searchIndexesTitleAndDescriptionButNeverTheWordsOrHashtags() {
        val event = set(mixed)

        assertEquals("Crypto giveaway spam\nLinks and phrases from the airdrop spam waves.", event.indexableContent())

        val fields = SearchFieldExtractor.extract(event)
        assertIs<IndexableFields.Tiered>(fields)
        assertEquals(listOf("Crypto giveaway spam"), fields.primary)
        assertEquals(listOf("Links and phrases from the airdrop spam waves."), fields.secondary)
        assertNull(fields.text)
        assertEquals(emptyList(), fields.hashtags)
    }

    @Test
    fun editsAreStampedAfterTheVersionTheyEdit() {
        val now = TimeUtils.now()
        // Same second as now, and a version whose clock ran an hour ahead.
        listOf(now, now + 3600).forEach { earlierAt ->
            val earlier = set(mixed, createdAt = earlierAt)
            listOf(
                MuteSetEvent.addWord(earlier, "new word"),
                MuteSetEvent.removeWord(earlier, "claim-airdrop.xyz"),
                MuteSetEvent.updateMetadata(earlier, "New title", null),
            ).forEach { assertTrue(it.createdAt > earlierAt, "edit of a set at $earlierAt stamped ${it.createdAt}") }
        }
        assertEquals(now + 3601, MuteSetEvent.addWord(set(mixed, createdAt = now + 3600), "new word").createdAt)
        // An older version is simply followed by now.
        assertTrue(MuteSetEvent.addWord(set(mixed, createdAt = 1700000000L), "new word").createdAt >= now)
    }

    @Test
    fun readsEveryKindOfEntry() {
        val event = set(mixed)

        assertEquals(listOf("b".repeat(64)), event.mutedUserIds())
        assertEquals(listOf("airdrop"), event.mutedHashtags())
        assertEquals(listOf("c".repeat(64)), event.mutedThreadIds())
        assertEquals(5, event.mutes().size)
        assertEquals(event.mutedUserIds(), event.linkedPubKeys())
        assertEquals(listOf("b".repeat(64)), event.pubKeyHints().map { it.pubkey })
        assertEquals(event.mutedThreadIds(), event.linkedEventIds())
    }

    @Test
    fun addAndRemoveAnyEntry() {
        val added = MuteSetEvent.add(set(mixed), UserTag("d".repeat(64)))
        assertEquals((mixed + arrayOf(arrayOf("p", "d".repeat(64)))).asLists(), added.tags.asLists())

        // The same person under another hint is the same entry.
        assertEquals(mixed.asLists(), MuteSetEvent.add(set(mixed), UserTag("b".repeat(64))).tags.asLists())

        val removed = MuteSetEvent.remove(set(mixed), UserTag("b".repeat(64)))
        assertEquals(mixed.remove { it[0] == "p" }.asLists(), removed.tags.asLists())
        assertEquals(mixed.remove { it[0] == "t" }.asLists(), MuteSetEvent.remove(set(mixed), HashtagTag("airdrop")).tags.asLists())
        assertEquals(mixed.asLists(), MuteSetEvent.add(set(mixed), HashtagTag("")).tags.asLists())
    }

    @Test
    fun aPersonWhoseKeyIsNotHexIsNotAnEntry() {
        val event = set(arrayOf(pTag, arrayOf("p", "z".repeat(64)), arrayOf("p", "\u4E2D".repeat(64), "wss://relay.example.com")))

        assertEquals(listOf(pTag[1]), event.mutedUserIds())
        assertEquals(listOf(pTag[1]), event.mutedUsers().map { it.pubKey })
        assertEquals(listOf(pTag[1]), event.pubKeyHints().map { it.pubkey })
    }
}
