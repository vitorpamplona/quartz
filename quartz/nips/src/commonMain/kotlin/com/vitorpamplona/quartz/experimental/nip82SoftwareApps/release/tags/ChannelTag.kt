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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags

import com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ChannelTag as Nip82ChannelTag
import com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ReleaseChannel as Nip82ReleaseChannel

/** The old name of [Nip82ReleaseChannel]. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ReleaseChannel instead. Removed in 3.0.0.",
    ReplaceWith("ReleaseChannel", "com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ReleaseChannel"),
)
object ReleaseChannel {
    const val MAIN = Nip82ReleaseChannel.MAIN
    const val BETA = Nip82ReleaseChannel.BETA
    const val NIGHTLY = Nip82ReleaseChannel.NIGHTLY
    const val DEV = Nip82ReleaseChannel.DEV
}

/** The old name of [Nip82ChannelTag], whose functions it calls. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ChannelTag instead. Removed in 3.0.0.",
    ReplaceWith("ChannelTag", "com.vitorpamplona.quartz.nip82SoftwareApps.release.tags.ChannelTag"),
)
class ChannelTag {
    companion object {
        const val TAG_NAME = Nip82ChannelTag.TAG_NAME

        fun parse(tag: Array<String>): String? = Nip82ChannelTag.parse(tag)

        fun assemble(channel: String) = Nip82ChannelTag.assemble(channel)
    }
}
