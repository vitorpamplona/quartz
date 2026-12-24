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
@file:Suppress("DEPRECATION") // the old names, forwarding to nip82SoftwareApps

package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.AddressHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.AddressHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.hashtags.HashtagTag
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-82 Software Application (kind 32267), under its draft package's name.
 *
 * NIP-82 left the drafts, and the class is now
 * [com.vitorpamplona.quartz.nip82SoftwareApps.application.SoftwareApplicationEvent], which
 * extends this one until 3.0.0 deletes it. What a caller of this name sees until then:
 * - the registry builds kind 32267 as the new class, which is still an instance of this one, so
 *   `is`, `as` and `when` branches on this name, and every member below, keep working, in
 *   source and in compiled code;
 * - an event built with this constructor is of this class only: `is` on the new name is false
 *   for it, and NIP-50 indexes its whole text in the body tier;
 * - [build] still returns a template of this class, whose signed event the registry builds as
 *   the new class.
 *
 * The members live here until 3.0.0 so that compiled callers of this class still link; the new
 * class inherits them.
 */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.SoftwareApplicationEvent instead. Removed in 3.0.0.",
    ReplaceWith("SoftwareApplicationEvent", "com.vitorpamplona.quartz.nip82SoftwareApps.application.SoftwareApplicationEvent"),
)
@Immutable
open class SoftwareApplicationEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    AddressHintProvider,
    SearchableEvent {
    // The [appLinks] (`a` tags: releases, related apps), so outbox can fetch them.
    override fun addressHints(): List<AddressHint> = tags.fastMapNotNull(ATag::parseAsHint)

    override fun linkedAddressIds(): List<String> = appLinkAddressIds()

    override fun indexableContent() = listOfNotNull(name(), summary(), content).joinToString("\n")

    // The read path: the same fields indexableContent() joins, handed over without
    // building the joined string a scan would throw away.
    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(name())) return
        if (!visitor.visit(summary())) return
        visitor.visit(content)
    }

    fun appId() = dTag()

    fun name() = tags.name()

    fun summary() = tags.summary()

    fun icon() = tags.icon()

    fun images() = tags.images()

    fun url() = tags.url()

    fun repository() = tags.repository()

    fun platforms() = tags.platforms()

    fun license() = tags.license()

    fun topics() = tags.mapNotNull(HashtagTag::parse)

    fun appLinks() = tags.mapNotNull(ATag::parse)

    /** NIP-82: the app's NIP-34 repository, its first `a` tag of kind 30617. */
    fun gitRepository(): ATag? = tags.firstNotNullOfOrNull { ATag.parseIfOfKind(it, GIT_REPOSITORY_KIND) }

    /** [appLinks] as validated address ids, in tag order, without building the [ATag]s. */
    fun appLinkAddressIds(): List<String> = tags.mapNotNull(ATag::parseValidAddress)

    companion object {
        const val KIND = 32267

        private val GIT_REPOSITORY_KIND = GitRepositoryEvent.KIND.toString()

        fun build(
            appId: String,
            name: String,
            description: String = "",
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<SoftwareApplicationEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, description, createdAt) {
            dTag(appId)
            name(name)
            initializer()
        }
    }
}
