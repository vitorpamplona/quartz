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
package com.vitorpamplona.quartz.nip51Lists.appCurationSet

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.PlatformTag
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nip51Lists.PrivateTagArrayEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.encryption.PrivateTagsInContent
import com.vitorpamplona.quartz.nip51Lists.remove
import com.vitorpamplona.quartz.nip51Lists.replaceAll
import com.vitorpamplona.quartz.nip51Lists.tags.DescriptionTag
import com.vitorpamplona.quartz.nip51Lists.tags.ImageTag
import com.vitorpamplona.quartz.nip51Lists.tags.NameTag
import com.vitorpamplona.quartz.nip51Lists.tags.TitleTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * NIP-82 app curation set, a NIP-51 set of kind [SoftwareApplicationEvent.KIND] applications made
 * for one platform. Apps are public `a` tags or NIP-44 private ones; pointers to other kinds aren't
 * allowed and are skipped.
 */
@Immutable
class AppCurationSetEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : PrivateTagArrayEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    AddressHintProvider,
    SearchableEvent {
    override fun indexableContent() = listOfNotNull(titleOrName(), description()).joinToString("\n")

    // The read path: the same fields indexableContent() joins, handed over without
    // building the joined string a scan would throw away.
    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(titleOrName())) return
        visitor.visit(description())
    }

    override fun addressHints() = tags.mapNotNull(AddressBookmark::parseAsHint)

    override fun linkedAddressIds() = appAddressIds()

    fun title() = tags.firstNotNullOfOrNull(TitleTag::parse)

    /** Zapstore names its sets with a `name` tag rather than NIP-51's `title`. */
    fun name() = tags.firstNotNullOfOrNull(NameTag::parse)

    fun titleOrName() = title() ?: name()

    fun description() = tags.firstNotNullOfOrNull(DescriptionTag::parse)

    fun image() = tags.firstNotNullOfOrNull(ImageTag::parse)

    /** The public apps, in order. */
    fun apps() = tags.appBookmarks()

    /** The private apps, in order, or null when [signer] cannot decrypt them. */
    suspend fun privateApps(signer: NostrSigner): List<AddressBookmark>? = privateTags(signer)?.appBookmarks()

    /** The address ids of the curated apps, validated, in tag order. */
    fun appAddressIds(): List<String> = tags.mapNotNull(AddressBookmark::parseValidAddress).filter { it.startsWith(APP_ADDRESS_PREFIX) }

    /** NIP-82 `f` tags, required: the platforms the curated apps were picked for (e.g. `android-arm64-v8a`). */
    fun platforms() = tags.mapNotNull(PlatformTag::parse)

    companion object {
        const val KIND = 30267

        private const val APP_ADDRESS_PREFIX = "${SoftwareApplicationEvent.KIND}:"

        private fun TagArray.appBookmarks() = mapNotNull(AddressBookmark::parse).filter { it.address.kind == SoftwareApplicationEvent.KIND }

        fun createAddress(
            pubKey: HexKey,
            dTag: String,
        ) = Address(KIND, pubKey, dTag)

        suspend fun add(
            earlierVersion: AppCurationSetEvent,
            app: AddressBookmark,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AppCurationSetEvent =
            resign(
                content = earlierVersion.content,
                tags = earlierVersion.tags.plusElement(app.toTagArray()),
                signer = signer,
                createdAt = createdAt,
            )

        /**
         * [add], to the private tags when [isPrivate]. These are decrypted first, so it throws what
         * [PrivateTagArrayEvent.decrypt] throws when [signer] can't, rather than lose them.
         */
        suspend fun add(
            earlierVersion: AppCurationSetEvent,
            app: AddressBookmark,
            isPrivate: Boolean,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AppCurationSetEvent =
            if (isPrivate) {
                resign(
                    content = PrivateTagsInContent.encryptNip44(earlierVersion.decrypt(signer).replaceAll(app.toTagIdOnly(), app.toTagArray()), signer),
                    tags = earlierVersion.tags,
                    signer = signer,
                    createdAt = createdAt,
                )
            } else {
                add(earlierVersion, app, signer, createdAt)
            }

        /** Removes [app] from the private tags; [remove] does the public ones. */
        suspend fun removePrivate(
            earlierVersion: AppCurationSetEvent,
            app: AddressBookmark,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AppCurationSetEvent =
            resign(
                content = PrivateTagsInContent.encryptNip44(earlierVersion.decrypt(signer).remove(app.toTagIdOnly()), signer),
                tags = earlierVersion.tags,
                signer = signer,
                createdAt = createdAt,
            )

        /** Removes [app] from the public tags; [removePrivate] does the private ones. */
        suspend fun remove(
            earlierVersion: AppCurationSetEvent,
            app: AddressBookmark,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.nextCreatedAt(earlierVersion.createdAt),
        ): AppCurationSetEvent =
            resign(
                content = earlierVersion.content,
                tags = earlierVersion.tags.remove(app.toTagIdOnly()),
                signer = signer,
                createdAt = createdAt,
            )

        suspend fun resign(
            content: String,
            tags: TagArray,
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): AppCurationSetEvent {
            val newTags = tags

            return signer.sign(createdAt, KIND, newTags, content)
        }

        /** A set for [platforms], which NIP-82 requires, with public and private apps. */
        @OptIn(ExperimentalUuidApi::class)
        suspend fun create(
            title: String,
            platforms: List<String>,
            publicApps: List<AddressBookmark>,
            privateApps: List<AddressBookmark>,
            signer: NostrSigner,
            description: String? = null,
            image: String? = null,
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
        ): AppCurationSetEvent =
            signer.sign(
                eventTemplate<AppCurationSetEvent>(
                    kind = KIND,
                    description = if (privateApps.isEmpty()) "" else PrivateTagsInContent.encryptNip44(privateApps.map { it.toTagArray() }.toTypedArray(), signer),
                    createdAt = createdAt,
                ) {
                    dTag(dTag)
                    title(title)
                    if (description != null) description(description)
                    if (image != null) image(image)
                    platforms(platforms)
                    apps(publicApps)
                },
            )

        @OptIn(ExperimentalUuidApi::class)
        suspend fun create(
            title: String = "",
            description: String? = null,
            image: String? = null,
            apps: List<AddressBookmark> = emptyList(),
            dTag: String = Uuid.random().toString(),
            signer: NostrSigner,
            createdAt: Long = TimeUtils.now(),
        ): AppCurationSetEvent {
            val template =
                build(title, apps, dTag, createdAt) {
                    if (description != null) description(description)
                    if (image != null) image(image)
                }
            return signer.sign(template)
        }

        @OptIn(ExperimentalUuidApi::class)
        fun build(
            title: String = "",
            apps: List<AddressBookmark> = emptyList(),
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            // NIP-82 requires the set's platforms: write them here, with [platforms].
            initializer: TagArrayBuilder<AppCurationSetEvent>.() -> Unit = {},
        ) = eventTemplate(
            kind = KIND,
            description = "",
            createdAt = createdAt,
        ) {
            dTag(dTag)
            title(title)
            apps(apps)

            initializer()
        }
    }
}
