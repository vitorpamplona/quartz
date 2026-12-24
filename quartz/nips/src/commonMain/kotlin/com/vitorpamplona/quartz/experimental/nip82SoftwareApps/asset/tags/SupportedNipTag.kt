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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags

import com.vitorpamplona.quartz.nip82SoftwareApps.asset.tags.SupportedNipTag as Nip82SupportedNipTag

/** The old name of [Nip82SupportedNipTag], whose functions it calls. */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.tags.SupportedNipTag instead. Removed in 3.0.0.",
    ReplaceWith("SupportedNipTag", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.tags.SupportedNipTag"),
)
class SupportedNipTag {
    companion object {
        const val TAG_NAME = Nip82SupportedNipTag.TAG_NAME

        fun parse(tag: Array<String>): String? = Nip82SupportedNipTag.parse(tag)

        fun assemble(nipId: String) = Nip82SupportedNipTag.assemble(nipId)

        fun assemble(nipIds: List<String>) = Nip82SupportedNipTag.assemble(nipIds)
    }
}
