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

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.AssetTag
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip82SoftwareApps.release.app as nip82App
import com.vitorpamplona.quartz.nip82SoftwareApps.release.appId as nip82AppId
import com.vitorpamplona.quartz.nip82SoftwareApps.release.channel as nip82Channel
import com.vitorpamplona.quartz.nip82SoftwareApps.release.commit as nip82Commit
import com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms as nip82Platforms
import com.vitorpamplona.quartz.nip82SoftwareApps.release.version as nip82Version

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.appId instead. Removed in 3.0.0.",
    ReplaceWith("appId()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.appId"),
)
fun TagArray.appId() = nip82AppId()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.version instead. Removed in 3.0.0.",
    ReplaceWith("version()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.version"),
)
fun TagArray.version() = nip82Version()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.channel instead. Removed in 3.0.0.",
    ReplaceWith("channel()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.channel"),
)
fun TagArray.channel() = nip82Channel()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.assets instead. Removed in 3.0.0.",
    ReplaceWith("assets()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.assets"),
)
fun TagArray.assets() = mapNotNull(AssetTag::parse)

/** The `a` tag pointing to the kind 32267 application, with its relay hint. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.app instead. Removed in 3.0.0.",
    ReplaceWith("app()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.app"),
)
fun TagArray.app() = nip82App()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.platforms"),
)
fun TagArray.platforms() = nip82Platforms()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.commit instead. Removed in 3.0.0.",
    ReplaceWith("commit()", "com.vitorpamplona.quartz.nip82SoftwareApps.release.commit"),
)
fun TagArray.commit() = nip82Commit()
