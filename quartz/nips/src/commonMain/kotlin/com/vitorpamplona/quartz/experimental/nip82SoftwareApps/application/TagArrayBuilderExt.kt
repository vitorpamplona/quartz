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

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.IconTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.ImageTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.LicenseTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.NameTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.RepositoryTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.SummaryTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.UrlTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.PlatformTag
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.name instead. Removed in 3.0.0.",
    ReplaceWith("name(name)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.name"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.name(name: String) = addUnique(NameTag.assemble(name))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.summary instead. Removed in 3.0.0.",
    ReplaceWith("summary(summary)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.summary"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.summary(summary: String) = addUnique(SummaryTag.assemble(summary))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.icon instead. Removed in 3.0.0.",
    ReplaceWith("icon(iconUrl)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.icon"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.icon(iconUrl: String) = addUnique(IconTag.assemble(iconUrl))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.image instead. Removed in 3.0.0.",
    ReplaceWith("image(imageUrl)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.image"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.image(imageUrl: String) = add(ImageTag.assemble(imageUrl))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.images instead. Removed in 3.0.0.",
    ReplaceWith("images(imageUrls)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.images"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.images(imageUrls: List<String>) = addAll(ImageTag.assemble(imageUrls))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.url instead. Removed in 3.0.0.",
    ReplaceWith("url(websiteUrl)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.url"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.url(websiteUrl: String) = addUnique(UrlTag.assemble(websiteUrl))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.repository instead. Removed in 3.0.0.",
    ReplaceWith("repository(repositoryUrl)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.repository"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.repository(repositoryUrl: String) = addUnique(RepositoryTag.assemble(repositoryUrl))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.platform instead. Removed in 3.0.0.",
    ReplaceWith("platform(platform)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.platform"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.platform(platform: String) = add(PlatformTag.assemble(platform))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms(platforms)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.platforms"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.platforms(platforms: List<String>) = addAll(PlatformTag.assemble(platforms))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.license instead. Removed in 3.0.0.",
    ReplaceWith("license(spdxId)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.license"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.license(spdxId: String) = addUnique(LicenseTag.assemble(spdxId))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.appLink instead. Removed in 3.0.0.",
    ReplaceWith("appLink(addressTag)", "com.vitorpamplona.quartz.nip82SoftwareApps.application.appLink"),
)
fun TagArrayBuilder<SoftwareApplicationEvent>.appLink(addressTag: String) = add(ATag.assemble(addressTag, null))
