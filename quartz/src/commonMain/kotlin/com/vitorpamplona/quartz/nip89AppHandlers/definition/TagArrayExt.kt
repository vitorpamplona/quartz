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
 * link on any platform may run code, read files, install an app, call or write to somebody, or reach
 * into the system or a browser (`javascript:`, `file:`, `intent:`, `itms-services:`, `tel:`, `sms:`,
 * `mailto:`, `chrome-extension:`, …): anybody can publish a handler.
 */
fun TagArray.linkTo(
    bech32: String,
    platform: PlatformType,
): String? = linkTo(bech32, platform) { true }

/**
 * The same, using only links whose scheme (in lower case, without the `:`) [acceptsScheme]. It
 * narrows what is used and never brings back a scheme that is refused for everybody.
 */
fun TagArray.linkTo(
    bech32: String,
    platform: PlatformType,
    acceptsScheme: (String) -> Boolean,
): String? {
    // NIP-19 entities only: whatever else came in would end up in a url somebody opens.
    if (bech32.isEmpty() || !bech32.all { it in 'a'..'z' || it in '0'..'9' }) return null
    val type = bech32.substringBeforeLast('1')
    var anyType: String? = null
    fastForEach { tag ->
        val link = PlatformLinkTag.parse(tag) ?: return@fastForEach
        if (link.platform != platform.code || PlatformLinkTag.PLACEHOLDER !in link.uri) return@fastForEach
        val scheme = safeSchemeOf(link.uri, platform)
        if (scheme == null || !acceptsScheme(scheme)) return@fastForEach
        if (link.entityType == type) return link.uri.replace(PlatformLinkTag.PLACEHOLDER, bech32)
        if (link.entityType.isNullOrEmpty() && anyType == null) anyType = link.uri
    }
    return anyType?.replace(PlatformLinkTag.PLACEHOLDER, bech32)
}

fun TagArray.supportedNips() = this.mapNotNull(SupportedNipTag::parse)

private val SCHEME = Regex("^([A-Za-z][A-Za-z0-9+.-]*):.+")

private val REFUSED_SCHEMES =
    setOf(
        // Runs code or shows what the link itself carries.
        "javascript",
        "vbscript",
        "livescript",
        "applescript",
        "data",
        "blob",
        "about",
        "view-source",
        "jar",
        "mhtml",
        "feed",
        // Files and other machines.
        "file",
        "filesystem",
        "content",
        "smb",
        "afp",
        "nfs",
        "ftp",
        "sftp",
        "ssh",
        "telnet",
        "ldap",
        "ldaps",
        "vnc",
        "rdp",
        // Other apps, the system's settings and the inside of a browser.
        "intent",
        "android-app",
        "shell",
        "search",
        "search-ms",
        "prefs",
        "app-prefs",
        "app-settings",
        "x-apple.systempreferences",
        "resource",
        "chrome",
        "edge",
        "opera",
        "brave",
        // Installs, and store pages.
        "itms",
        "itmss",
        "itms-apps",
        "itms-appss",
        "itms-services",
        "itms-beta",
        "macappstore",
        "macappstores",
        "market",
        "apt",
        // Calls and messages.
        "tel",
        "telprompt",
        "callto",
        "wtai",
        "sip",
        "sips",
        "facetime",
        "facetime-audio",
        "facetime-prompt",
        "sms",
        "smsto",
        "mms",
        "mmsto",
        "imessage",
        "mailto",
    )

/** Every browser has its own `…-extension:`, and Windows an `ms-…:` for each part of itself. */
private fun isRefused(scheme: String) = scheme in REFUSED_SCHEMES || scheme.endsWith("-extension") || scheme.startsWith("ms-") || scheme.startsWith("chrome-")

/** The scheme of [uri], in lower case; null when no app should open it. */
private fun safeSchemeOf(
    uri: String,
    platform: PlatformType,
): String? {
    // Browsers skip spaces and line breaks inside a scheme, so `java\nscript:` would run.
    if (uri.any { it <= ' ' || it == '\u007F' }) return null
    val scheme =
        SCHEME
            .find(uri)
            ?.groupValues
            ?.get(1)
            ?.lowercase() ?: return null
    val isSafe = if (platform == PlatformType.WEB) scheme == "https" || scheme == "http" else !isRefused(scheme)
    return if (isSafe) scheme else null
}
