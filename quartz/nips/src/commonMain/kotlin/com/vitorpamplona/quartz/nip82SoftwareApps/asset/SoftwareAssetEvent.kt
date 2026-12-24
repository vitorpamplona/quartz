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
package com.vitorpamplona.quartz.nip82SoftwareApps.asset

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent as DraftSoftwareAssetEvent

/**
 * NIP-82 Software Asset (kind 3063).
 *
 * A regular non-replaceable event that cryptographically ties an app install
 * artifact to a SHA-256 hash. It extends the NIP-94 kind 1063 tag set with
 * software-asset-specific tags such as `version`, `f` (platform) and
 * `apk_certificate_hash`.
 *
 * Until 3.0.0 it extends the class of the same name in the draft package,
 * `experimental.nip82SoftwareApps`, and inherits its readers from there ([appId], [url],
 * [filename], [mimeType], [hash], [sizeInBytes], [version], [platforms], [minPlatformVersion],
 * [targetPlatformVersion], [supportedNips], [variant], [commit], [minAllowedVersion],
 * [versionCode], [minAllowedVersionCode], [apkCertificateHashes], [webContent]): events the
 * registry builds as this class are still instances of the old one, so code written against
 * the draft name keeps working. 3.0.0 moves the members here and drops the old class.
 */
@Immutable
class SoftwareAssetEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : @Suppress("DEPRECATION")
    DraftSoftwareAssetEvent(id, pubKey, createdAt, tags, content, sig) {
    companion object {
        const val KIND = 3063

        fun build(
            appId: String,
            mimeType: String,
            hash: String,
            version: String,
            assetUrl: String? = null,
            sizeInBytes: Int? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<SoftwareAssetEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            appId(appId)
            mimeType(mimeType)
            hash(hash)
            version(version)
            assetUrl?.let { url(it) }
            sizeInBytes?.let { sizeInBytes(it) }
            initializer()
        }
    }
}
