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
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.EventTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.HashtagTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.MuteTag
import com.vitorpamplona.quartz.nip51Lists.muteList.tags.UserTag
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
 * Its entries are pubkeys (`p`), hashtags (`t`), words (`word`, lowercase) and threads (`e`), all
 * public; `description` should say what it mutes and how items get added. The edit builders
 * ([add], [remove], [updateMetadata]) carry every other tag forward unchanged, in order, including
 * ones this class does not understand, and keep `content` as it was. It writes no private
 * (encrypted) entries: a subscriber could not read them. An edit is stamped after the version it edits by default
 * ([TimeUtils.nextCreatedAt]), so two edits within one second, or of a version whose clock ran
 * ahead, do not lose to NIP-01's same-`created_at` tie-break.
 *
 * Not the same as [com.vitorpamplona.quartz.nip51Lists.kindMuteSet.KindMuteSetEvent] (kind 30007),
 * which mutes people per kind and is addressed by that kind. This one is a named, shareable set
 * addressed by a random `d`.
 *
 * Searchable by its title and description only. The entries are never indexed: a spam list must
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
    PubKeyHintProvider,
    EventHintProvider,
    SearchableEvent {
    override fun pubKeyHints() = tags.mapNotNull(UserTag::parseAsHint)

    /** `MUTE`: the muted people (`p`). */
    override fun linkedPubKeys() = mutedUserIds()

    override fun eventHints() = tags.mapNotNull(EventTag::parseAsHint)

    /** `MUTE`: the muted threads (`e`). */
    override fun linkedEventIds() = mutedThreadIds()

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

    /** Every entry (`p`, `t`, `word`, `e`), in order. */
    fun mutes(): List<MuteTag> = tags.mapNotNull(MuteTag::parse)

    /** The muted people (`p`), in order. */
    fun mutedUsers(): List<UserTag> = tags.mapNotNull(UserTag::parse)

    fun mutedUserIds(): List<HexKey> = tags.mapNotNull(UserTag::parseKey)

    /** The muted threads (`e`), in order. */
    fun mutedThreads(): List<EventTag> = tags.mapNotNull(EventTag::parse)

    fun mutedThreadIds(): List<HexKey> = tags.mapNotNull(EventTag::parseId)

    /** The muted hashtags (`t`), in order. */
    fun mutedHashtags(): List<String> = tags.mapNotNull(HashtagTag::parseId)

    companion object {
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
         * [earlierVersion] with [mute] appended. Every other tag stays, in order. An entry that is
         * already there (same person, hashtag, word or thread, whatever its hints) is not repeated.
         */
        fun add(
            earlierVersion: MuteSetEvent,
            mute: MuteTag,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): EventTemplate<MuteSetEvent> {
            val id = mute.toTagIdOnly()
            val repeated = id[1].isEmpty() || earlierVersion.tags.isTagged(id[0], id[1])
            return edit(earlierVersion, if (repeated) earlierVersion.tags else earlierVersion.tags.plusElement(mute.toTagArray()), createdAt)
        }

        /** [earlierVersion] without any entry equal to [mute], whatever its hints. Every other tag stays, in order. */
        fun remove(
            earlierVersion: MuteSetEvent,
            mute: MuteTag,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ) = edit(earlierVersion, earlierVersion.tags.remove(mute.toTagIdOnly()), createdAt)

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
