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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.isTagged
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.WordTag
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.tags.DescriptionTag
import com.vitorpamplona.quartz.nip51Lists.tags.TitleTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * A NIP-51 mute set: a named, public list of things to mute that other users can subscribe to.
 *
 * NIP-51 allows `p`, `t`, `word` and `e` entries in a mute set. This class reads and writes only
 * the public `word` entries; the edit builders ([addWord], [removeWord], [updateMetadata]) carry
 * every other tag forward unchanged, in order, including ones this class does not understand, and
 * keep `content` as it was. It writes no private (encrypted) entries: a subscriber could not read
 * them. An edit is stamped after the version it edits by default
 * ([TimeUtils.nextCreatedAt]), so two edits within one second, or of a version whose clock ran
 * ahead, do not lose to NIP-01's same-`created_at` tie-break.
 *
 * Not the same as [com.vitorpamplona.quartz.nip51Lists.kindMuteSet.KindMuteSetEvent] (kind 30007),
 * which mutes people per kind and is addressed by that kind. This one is a named, shareable set
 * addressed by a random `d`.
 *
 * Searchable by its title and description only. The words are never indexed: a spam list must
 * not be found by searching for the spam it lists.
 */
@Immutable
class MuteSetEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    SearchableEvent {
    override fun indexableContent() = listOfNotNull(title(), description()).joinToString("\n")

    // The read path: the same fields indexableContent() joins, without the join.
    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(title())) return
        visitor.visit(description())
    }

    fun title() = tags.title()

    fun description() = tags.description()

    /** The public words to mute, in order. */
    fun words() = tags.words()

    companion object {
        /**
         * Not a row in NIP-51 yet. 30029 was picked because nobody publishes it: it is in no registry,
         * and public relays held no event of this kind.
         */
        const val KIND = 30029

        fun createAddress(
            pubKey: HexKey,
            dTag: String,
        ) = Address(KIND, pubKey, dTag)

        /** A new set. A null or empty [title] or [description] writes no tag; repeated [words] are written once. */
        @OptIn(ExperimentalUuidApi::class)
        fun build(
            title: String? = null,
            description: String? = null,
            words: List<String> = emptyList(),
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<MuteSetEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            dTag(dTag)
            if (!title.isNullOrEmpty()) title(title)
            if (!description.isNullOrEmpty()) description(description)
            words(words)

            initializer()
        }

        /**
         * [earlierVersion] with [word] appended. Every other tag stays, in order. A word that is
         * already there (exact match) or an empty one leaves the tags as they were.
         */
        fun addWord(
            earlierVersion: MuteSetEvent,
            word: String,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ) = edit(
            earlierVersion,
            if (word.isEmpty() || earlierVersion.tags.isTagged(WordTag.TAG_NAME, word)) {
                earlierVersion.tags
            } else {
                earlierVersion.tags.plusElement(WordTag.assemble(word))
            },
            createdAt,
        )

        /** [earlierVersion] without any `word` tag equal to [word]. Every other tag stays, in order. */
        fun removeWord(
            earlierVersion: MuteSetEvent,
            word: String,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ) = edit(earlierVersion, earlierVersion.tags.remove { WordTag.isTagged(it, word) }, createdAt)

        /**
         * [earlierVersion] with its title and description set to [title] and [description]. Each
         * replaces every existing tag of its name and is written at the end; null or empty
         * removes it. Every other tag stays, in order.
         */
        fun updateMetadata(
            earlierVersion: MuteSetEvent,
            title: String?,
            description: String?,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): EventTemplate<MuteSetEvent> {
            val newTags = ArrayList<Array<String>>(earlierVersion.tags.size + 2)
            earlierVersion.tags.filterNotTo(newTags) { it.firstOrNull().let { name -> name == TitleTag.TAG_NAME || name == DescriptionTag.TAG_NAME } }
            if (!title.isNullOrEmpty()) newTags.add(TitleTag.assemble(title))
            if (!description.isNullOrEmpty()) newTags.add(DescriptionTag.assemble(description))
            return edit(earlierVersion, newTags.toTypedArray(), createdAt)
        }

        private fun edit(
            earlierVersion: MuteSetEvent,
            tags: TagArray,
            createdAt: Long,
        ) = EventTemplate<MuteSetEvent>(createdAt, KIND, tags, earlierVersion.content)
    }
}
