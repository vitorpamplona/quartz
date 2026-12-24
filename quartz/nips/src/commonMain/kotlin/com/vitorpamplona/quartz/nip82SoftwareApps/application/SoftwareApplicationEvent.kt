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
package com.vitorpamplona.quartz.nip82SoftwareApps.application

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent as DraftSoftwareApplicationEvent

/**
 * NIP-82 Software Application (kind 32267).
 *
 * A parameterizable replaceable event describing a software application.
 * Published per-application by the maintainer, identified by the `d` tag
 * (usually the reverse-domain bundle id, e.g. `com.example.app`).
 *
 * Until 3.0.0 it extends the class of the same name in the draft package,
 * `experimental.nip82SoftwareApps`, and inherits its readers from there ([appId], [name],
 * [summary], [icon], [images], [url], [repository], [platforms], [license], [topics],
 * [appLinks], [gitRepository], [appLinkAddressIds]), its hints and its NIP-50 fields: events the
 * registry builds as this class are still instances of the old one, so code written against
 * the draft name keeps working. 3.0.0 moves the members here and drops the old class.
 */
@Immutable
class SoftwareApplicationEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : @Suppress("DEPRECATION")
    DraftSoftwareApplicationEvent(id, pubKey, createdAt, tags, content, sig) {
    companion object {
        const val KIND = 32267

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
