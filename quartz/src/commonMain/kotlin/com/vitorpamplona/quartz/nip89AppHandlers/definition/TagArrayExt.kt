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
package com.vitorpamplona.quartz.nip89AppHandlers.definition

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.fastForEach
import com.vitorpamplona.quartz.nip89AppHandlers.PlatformType
import com.vitorpamplona.quartz.nip89AppHandlers.definition.tags.PlatformLinkTag
import com.vitorpamplona.quartz.nip89AppHandlers.definition.tags.SupportedNipTag

fun TagArray.platformLinks() = this.mapNotNull(PlatformLinkTag::parse)

/**
 * The link that opens [bech32] (a NIP-19 entity: `naddr1…`, `nevent1…`) in this app on [platform], with
 * NIP-89's `<bech32>` filled in. A link made for that entity type comes before one for any type; a link
 * for another type, or with no place for the entity, is not used. A web link has to be `http(s)`, and no
 * link on any platform may run code, read files or reach into another app (`javascript:`, `data:`,
 * `file:`, `content:`, `intent:`, …): anybody can publish a handler.
 */
fun TagArray.linkTo(
    bech32: String,
    platform: PlatformType,
): String? {
    // NIP-19 entities only: whatever else came in would end up in a url somebody opens.
    if (bech32.isEmpty() || !bech32.all { it in 'a'..'z' || it in '0'..'9' }) return null
    val type = bech32.substringBeforeLast('1')
    var anyType: String? = null
    fastForEach { tag ->
        val link = PlatformLinkTag.parse(tag) ?: return@fastForEach
        if (link.platform != platform.code || PlatformLinkTag.PLACEHOLDER !in link.uri) return@fastForEach
        if (!isSafeLink(link.uri, platform)) return@fastForEach
        if (link.entityType == type) return link.uri.replace(PlatformLinkTag.PLACEHOLDER, bech32)
        if (link.entityType.isNullOrEmpty() && anyType == null) anyType = link.uri
    }
    return anyType?.replace(PlatformLinkTag.PLACEHOLDER, bech32)
}

fun TagArray.supportedNips() = this.mapNotNull(SupportedNipTag::parse)

private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):.+")

private val REFUSED_SCHEMES =
    setOf("javascript", "vbscript", "data", "blob", "file", "filesystem", "content", "intent", "android-app", "about", "view-source", "jar", "chrome")

private fun isSafeLink(
    uri: String,
    platform: PlatformType,
): Boolean {
    // Browsers skip spaces and line breaks inside a scheme, so `java\nscript:` would run.
    if (uri.any { it <= ' ' || it == '\u007F' }) return false
    val scheme =
        SCHEME
            .find(uri)
            ?.groupValues
            ?.get(1)
            ?.lowercase() ?: return false
    if (platform == PlatformType.WEB) return scheme == "https" || scheme == "http"
    return scheme !in REFUSED_SCHEMES
}
