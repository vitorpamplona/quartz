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

package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.AssetTag
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip82SoftwareApps.release.app as nip82App
import com.vitorpamplona.quartz.nip82SoftwareApps.release.appId as nip82AppId
import com.vitorpamplona.quartz.nip82SoftwareApps.release.channel as nip82Channel
import com.vitorpamplona.quartz.nip82SoftwareApps.release.platform as nip82Platform
import com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms as nip82Platforms
import com.vitorpamplona.quartz.nip82SoftwareApps.release.version as nip82Version

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.appId instead. Removed in 3.0.0.",
    ReplaceWith("appId(appId)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.appId"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.appId(appId: String) = nip82AppId(appId)

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.version instead. Removed in 3.0.0.",
    ReplaceWith("version(version)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.version"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.version(version: String) = nip82Version(version)

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.channel instead. Removed in 3.0.0.",
    ReplaceWith("channel(channel)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.channel"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.channel(channel: String) = nip82Channel(channel)

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.asset instead. Removed in 3.0.0.",
    ReplaceWith("asset(asset)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.asset"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.asset(asset: EventHintBundle<SoftwareAssetEvent>) = add(AssetTag.assemble(asset))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.assets instead. Removed in 3.0.0.",
    ReplaceWith("assets(assets)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.assets"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.assets(assets: List<EventHintBundle<SoftwareAssetEvent>>) = addAll(AssetTag.assemble(assets))

/** NIP-82: the `a` pointer to the kind 32267 application this release belongs to. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.app instead. Removed in 3.0.0.",
    ReplaceWith("app(app)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.app"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.app(app: ATag) = nip82App(app)

/** NIP-82: one aggregate platform. Duplicates are dropped: the release carries the union of its assets' `f` tags. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.platform instead. Removed in 3.0.0.",
    ReplaceWith("platform(platform)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.platform"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.platform(platform: String) = nip82Platform(platform)

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms(platforms)", "com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms"),
)
fun TagArrayBuilder<ReleaseArtifactSetEvent>.platforms(platforms: List<String>) = nip82Platforms(platforms)
