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
package com.vitorpamplona.quartz.nipCDSlashCommands.installed

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.diff.DiffableEvent
import com.vitorpamplona.quartz.nip01Core.diff.ListDiff
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.SignerExceptions
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.replaceAll
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-CD's installed slash commands, a NIP-51 standard list: `a` pointers to the
 * [SlashCommandEvent]s, anyone's, the user wants available, which a client completes from and shows
 * invocations of. One per user, replaceable. Each entry is `["a", "<definition address>", "<relay hint>"]`.
 *
 * Like the other standard lists, entries can be public tags or NIP-44 private tags. [create],
 * [add] and [remove] carry every other public and private tag forward, including pointers to other
 * kinds and tags this class does not understand. [add] and [remove] stamp the new version after
 * the one they edit by default ([TimeUtils.nextCreatedAt]), so two edits within one second, or of
 * a version whose clock ran ahead, do not lose to NIP-01's same-`created_at` tie-break.
 *
 * Not searchable: it holds only pointers, mostly encrypted.
 */
@Immutable
class InstalledSlashCommandsEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : PrivateTagArrayEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    DiffableEvent<InstalledSlashCommandsDiff>,
    AddressHintProvider {
    override fun addressHints() = tags.mapNotNull(AddressBookmark::parseAsHint)

    /** `INSTALLED`: the public commands in this list (`a`). */
    override fun linkedAddressIds() = installedAddressIds()

    override fun diffFrom(older: Event): InstalledSlashCommandsDiff? {
        if (older !is InstalledSlashCommandsEvent || older.pubKey != pubKey || older.dTag() != dTag()) return null
        return InstalledSlashCommandsDiff(
            ListDiff.of(older.publicInstalledSlashCommands(), publicInstalledSlashCommands(), { it.address }, { a, b -> a.relayHint == b.relayHint }),
            privateItemsChangeFrom(older),
        )
    }

    /** The public entries: `a` pointers to kind [SlashCommandEvent.KIND], in tag order. */
    fun publicInstalledSlashCommands(): List<AddressBookmark> = tags.installedSlashCommandBookmarks()

    /** The public `a` entries' address ids, of any kind, in tag order; [publicInstalledSlashCommands] keeps only slash commands. */
    fun installedAddressIds(): List<String> = tags.mapNotNull(AddressBookmark::parseValidAddress)

    /** The private entries, or null when [signer] cannot decrypt them. */
    suspend fun privateInstalledSlashCommands(signer: NostrSigner): List<AddressBookmark>? = privateTags(signer)?.installedSlashCommandBookmarks()

    companion object {
        const val KIND = 10992
        const val FIXED_D_TAG = ""

        fun createAddress(pubKey: HexKey) = Address(KIND, pubKey, FIXED_D_TAG)

        suspend fun create(
            command: AddressBookmark,
            isPrivate: Boolean,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): InstalledSlashCommandsEvent =
            if (isPrivate) {
                create(publicCommands = emptyList(), privateCommands = listOf(command), signer = signer, createdAt = createdAt)
            } else {
                create(publicCommands = listOf(command), privateCommands = emptyList(), signer = signer, createdAt = createdAt)
            }

        /**
         * Adds [command] to the public tags or to the private ones. An entry for the same address
         * in that part is replaced, so the list keeps one, with the new relay hint, at the end.
         *
         * When [isPrivate], the existing private tags are decrypted first, and re-encrypted with the
         * new entry. If [signer] cannot decrypt them, [add] throws what [PrivateTagArrayEvent.decrypt] threw
         * ([SignerExceptions.UnauthorizedDecryptionException] when [signer] is not the author)
         * rather than re-encrypt without them and lose them.
         */
        suspend fun add(
            earlierVersion: InstalledSlashCommandsEvent,
            command: AddressBookmark,
            isPrivate: Boolean,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): InstalledSlashCommandsEvent =
            if (isPrivate) {
                resign(
                    tags = earlierVersion.tags,
                    privateTags = earlierVersion.decrypt(signer).replaceAll(command.toTagIdOnly(), command.toTagArray()),
                    signer = signer,
                    createdAt = createdAt,
                )
            } else {
                resign(
                    content = earlierVersion.content,
                    tags = earlierVersion.tags.replaceAll(command.toTagIdOnly(), command.toTagArray()),
                    signer = signer,
                    createdAt = createdAt,
                )
            }

        /**
         * Removes every entry for [command], public and private.
         *
         * When the list has private tags and [signer] cannot decrypt them, [remove] throws what
         * [PrivateTagArrayEvent.decrypt] threw ([SignerExceptions.UnauthorizedDecryptionException] when [signer] is not
         * the author): the command may be among them, and republishing the list unchanged
         * would look like a removal that never happened.
         */
        suspend fun remove(
            earlierVersion: InstalledSlashCommandsEvent,
            command: Address,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): InstalledSlashCommandsEvent {
            val idOnly = AddressBookmark.assemble(command, null)
            val publicTags = earlierVersion.tags.remove(idOnly)
            if (earlierVersion.content.isBlank()) {
                return resign(content = earlierVersion.content, tags = publicTags, signer = signer, createdAt = createdAt)
            }
            return resign(tags = publicTags, privateTags = earlierVersion.decrypt(signer).remove(idOnly), signer = signer, createdAt = createdAt)
        }

        suspend fun resign(
            tags: TagArray,
            privateTags: TagArray,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ) = resign(
            content = PrivateTagsInContent.encryptNip44(privateTags, signer),
            tags = tags,
            signer = signer,
            createdAt = createdAt,
        )

        suspend fun resign(
            content: String,
            tags: TagArray,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): InstalledSlashCommandsEvent = signer.sign(createdAt, KIND, tags, content)

        suspend fun create(
            publicCommands: List<AddressBookmark> = emptyList(),
            privateCommands: List<AddressBookmark> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): InstalledSlashCommandsEvent = signer.sign(build(publicCommands, privateCommands, signer, createdAt))

        suspend fun build(
            publicCommands: List<AddressBookmark> = emptyList(),
            privateCommands: List<AddressBookmark> = emptyList(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<InstalledSlashCommandsEvent>.() -> Unit = {},
        ) = eventTemplate<InstalledSlashCommandsEvent>(
            kind = KIND,
            description = PrivateTagsInContent.encryptNip44(privateCommands.map { it.toTagArray() }.toTypedArray(), signer),
            createdAt = createdAt,
        ) {
            installedSlashCommands(publicCommands)

            initializer()
        }
    }
}
