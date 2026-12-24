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

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.ApkCertificateHashTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.CommitTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.FilenameTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.MinAllowedVersionCodeTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.MinAllowedVersionTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.MinPlatformVersionTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.SupportedNipTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.TargetPlatformVersionTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.VariantTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.VersionCodeTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.WebContentTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.AppIdTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.VersionTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.PlatformTag
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip94FileMetadata.tags.HashSha256Tag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.MimeTypeTag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.SizeTag
import com.vitorpamplona.quartz.nip94FileMetadata.tags.UrlTag

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.appId instead. Removed in 3.0.0.",
    ReplaceWith("appId(appId)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.appId"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.appId(appId: String) = addUnique(AppIdTag.assemble(appId))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.url instead. Removed in 3.0.0.",
    ReplaceWith("url(url)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.url"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.url(url: String) = addUnique(UrlTag.assemble(url))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.filename instead. Removed in 3.0.0.",
    ReplaceWith("filename(filename)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.filename"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.filename(filename: String) = addUnique(FilenameTag.assemble(filename))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.mimeType instead. Removed in 3.0.0.",
    ReplaceWith("mimeType(mimeType)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.mimeType"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.mimeType(mimeType: String) = addUnique(MimeTypeTag.assemble(mimeType))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.hash instead. Removed in 3.0.0.",
    ReplaceWith("hash(hash)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.hash"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.hash(hash: String) = addUnique(HashSha256Tag.assemble(hash))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.sizeInBytes instead. Removed in 3.0.0.",
    ReplaceWith("sizeInBytes(sizeInBytes)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.sizeInBytes"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.sizeInBytes(sizeInBytes: Int) = addUnique(SizeTag.assemble(sizeInBytes))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.version instead. Removed in 3.0.0.",
    ReplaceWith("version(version)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.version"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.version(version: String) = addUnique(VersionTag.assemble(version))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.platform instead. Removed in 3.0.0.",
    ReplaceWith("platform(platform)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.platform"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.platform(platform: String) = add(PlatformTag.assemble(platform))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.platforms instead. Removed in 3.0.0.",
    ReplaceWith("platforms(platforms)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.platforms"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.platforms(platforms: List<String>) = addAll(PlatformTag.assemble(platforms))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minPlatformVersion instead. Removed in 3.0.0.",
    ReplaceWith("minPlatformVersion(version)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minPlatformVersion"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.minPlatformVersion(version: String) = addUnique(MinPlatformVersionTag.assemble(version))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.targetPlatformVersion instead. Removed in 3.0.0.",
    ReplaceWith("targetPlatformVersion(version)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.targetPlatformVersion"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.targetPlatformVersion(version: String) = addUnique(TargetPlatformVersionTag.assemble(version))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNip instead. Removed in 3.0.0.",
    ReplaceWith("supportedNip(nipId)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNip"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.supportedNip(nipId: String) = add(SupportedNipTag.assemble(nipId))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNips instead. Removed in 3.0.0.",
    ReplaceWith("supportedNips(nipIds)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.supportedNips"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.supportedNips(nipIds: List<String>) = addAll(SupportedNipTag.assemble(nipIds))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.variant instead. Removed in 3.0.0.",
    ReplaceWith("variant(variant)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.variant"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.variant(variant: String) = addUnique(VariantTag.assemble(variant))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.commit instead. Removed in 3.0.0.",
    ReplaceWith("commit(commit)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.commit"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.commit(commit: String) = addUnique(CommitTag.assemble(commit))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersion instead. Removed in 3.0.0.",
    ReplaceWith("minAllowedVersion(version)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersion"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.minAllowedVersion(version: String) = addUnique(MinAllowedVersionTag.assemble(version))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.versionCode instead. Removed in 3.0.0.",
    ReplaceWith("versionCode(versionCode)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.versionCode"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.versionCode(versionCode: Long) = addUnique(VersionCodeTag.assemble(versionCode))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersionCode instead. Removed in 3.0.0.",
    ReplaceWith("minAllowedVersionCode(versionCode)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.minAllowedVersionCode"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.minAllowedVersionCode(versionCode: Long) = addUnique(MinAllowedVersionCodeTag.assemble(versionCode))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHash instead. Removed in 3.0.0.",
    ReplaceWith("apkCertificateHash(hash)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHash"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.apkCertificateHash(hash: String) = add(ApkCertificateHashTag.assemble(hash))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHashes instead. Removed in 3.0.0.",
    ReplaceWith("apkCertificateHashes(hashes)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.apkCertificateHashes"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.apkCertificateHashes(hashes: List<String>) = addAll(ApkCertificateHashTag.assemble(hashes))

@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.webContent instead. Removed in 3.0.0.",
    ReplaceWith("webContent(url)", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.webContent"),
)
fun TagArrayBuilder<SoftwareAssetEvent>.webContent(url: String) = addUnique(WebContentTag.assemble(url))
