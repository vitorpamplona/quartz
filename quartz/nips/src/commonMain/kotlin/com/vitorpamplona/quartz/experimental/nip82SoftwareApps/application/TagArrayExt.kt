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

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip82SoftwareApps.application.icon as nip82Icon
import com.vitorpamplona.quartz.nip82SoftwareApps.application.images as nip82Images
import com.vitorpamplona.quartz.nip82SoftwareApps.application.license as nip82License
import com.vitorpamplona.quartz.nip82SoftwareApps.application.name as nip82Name
import com.vitorpamplona.quartz.nip82SoftwareApps.application.platforms as nip82Platforms
import com.vitorpamplona.quartz.nip82SoftwareApps.application.repository as nip82Repository
import com.vitorpamplona.quartz.nip82SoftwareApps.application.summary as nip82Summary
import com.vitorpamplona.quartz.nip82SoftwareApps.application.url as nip82Url

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.name instead. Removed in 3.0.0.",
    ReplaceWith("name()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.name"),
)
fun TagArray.name() = nip82Name()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.summary instead. Removed in 3.0.0.",
    ReplaceWith("summary()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.summary"),
)
fun TagArray.summary() = nip82Summary()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.icon instead. Removed in 3.0.0.",
    ReplaceWith("icon()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.icon"),
)
fun TagArray.icon() = nip82Icon()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.images instead. Removed in 3.0.0.",
    ReplaceWith("images()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.images"),
)
fun TagArray.images() = nip82Images()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.url instead. Removed in 3.0.0.",
    ReplaceWith("url()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.url"),
)
fun TagArray.url() = nip82Url()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.repository instead. Removed in 3.0.0.",
    ReplaceWith("repository()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.repository"),
)
fun TagArray.repository() = nip82Repository()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.platforms"),
)
fun TagArray.platforms() = nip82Platforms()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.application.license instead. Removed in 3.0.0.",
    ReplaceWith("license()", "com.vitorpamplona.quartz.nip82SoftwareApps.application.license"),
)
fun TagArray.license() = nip82License()
