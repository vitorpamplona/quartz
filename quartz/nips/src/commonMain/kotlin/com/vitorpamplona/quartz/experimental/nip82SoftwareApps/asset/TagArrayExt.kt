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

package com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset

import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHashes as nip82ApkCertificateHashes
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.appId as nip82AppId
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.commit as nip82Commit
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.filename as nip82Filename
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.hash as nip82Hash
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.mimeType as nip82MimeType
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersion as nip82MinAllowedVersion
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersionCode as nip82MinAllowedVersionCode
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.minPlatformVersion as nip82MinPlatformVersion
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.platforms as nip82Platforms
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.sizeInBytes as nip82SizeInBytes
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNips as nip82SupportedNips
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.targetPlatformVersion as nip82TargetPlatformVersion
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.url as nip82Url
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.variant as nip82Variant
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.version as nip82Version
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.versionCode as nip82VersionCode
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.webContent as nip82WebContent

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.appId instead. Removed in 3.0.0.",
    ReplaceWith("appId()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.appId"),
)
fun TagArray.appId() = nip82AppId()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.url instead. Removed in 3.0.0.",
    ReplaceWith("url()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.url"),
)
fun TagArray.url() = nip82Url()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.filename instead. Removed in 3.0.0.",
    ReplaceWith("filename()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.filename"),
)
fun TagArray.filename() = nip82Filename()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.mimeType instead. Removed in 3.0.0.",
    ReplaceWith("mimeType()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.mimeType"),
)
fun TagArray.mimeType() = nip82MimeType()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.hash instead. Removed in 3.0.0.",
    ReplaceWith("hash()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.hash"),
)
fun TagArray.hash() = nip82Hash()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.sizeInBytes instead. Removed in 3.0.0.",
    ReplaceWith("sizeInBytes()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.sizeInBytes"),
)
fun TagArray.sizeInBytes() = nip82SizeInBytes()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.version instead. Removed in 3.0.0.",
    ReplaceWith("version()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.version"),
)
fun TagArray.version() = nip82Version()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.platforms"),
)
fun TagArray.platforms() = nip82Platforms()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minPlatformVersion instead. Removed in 3.0.0.",
    ReplaceWith("minPlatformVersion()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minPlatformVersion"),
)
fun TagArray.minPlatformVersion() = nip82MinPlatformVersion()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.targetPlatformVersion instead. Removed in 3.0.0.",
    ReplaceWith("targetPlatformVersion()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.targetPlatformVersion"),
)
fun TagArray.targetPlatformVersion() = nip82TargetPlatformVersion()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNips instead. Removed in 3.0.0.",
    ReplaceWith("supportedNips()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNips"),
)
fun TagArray.supportedNips() = nip82SupportedNips()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.variant instead. Removed in 3.0.0.",
    ReplaceWith("variant()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.variant"),
)
fun TagArray.variant() = nip82Variant()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.commit instead. Removed in 3.0.0.",
    ReplaceWith("commit()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.commit"),
)
fun TagArray.commit() = nip82Commit()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersion instead. Removed in 3.0.0.",
    ReplaceWith("minAllowedVersion()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersion"),
)
fun TagArray.minAllowedVersion() = nip82MinAllowedVersion()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.versionCode instead. Removed in 3.0.0.",
    ReplaceWith("versionCode()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.versionCode"),
)
fun TagArray.versionCode() = nip82VersionCode()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersionCode instead. Removed in 3.0.0.",
    ReplaceWith("minAllowedVersionCode()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersionCode"),
)
fun TagArray.minAllowedVersionCode() = nip82MinAllowedVersionCode()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHashes instead. Removed in 3.0.0.",
    ReplaceWith("apkCertificateHashes()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHashes"),
)
fun TagArray.apkCertificateHashes() = nip82ApkCertificateHashes()

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.webContent instead. Removed in 3.0.0.",
    ReplaceWith("webContent()", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.webContent"),
)
fun TagArray.webContent() = nip82WebContent()
