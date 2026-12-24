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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * NIP-82 Software Asset (kind 3063), under its draft package's name.
 *
 * NIP-82 left the drafts, and the class is now
 * [com.vitorpamplona.quartz.nip82SoftwareApps.asset.SoftwareAssetEvent], which extends this one
 * until 3.0.0 deletes it. What a caller of this name sees until then:
 * - the registry builds kind 3063 as the new class, which is still an instance of this one, so
 *   `is`, `as` and `when` branches on this name, and every member below, keep working, in
 *   source and in compiled code;
 * - an event built with this constructor is of this class only: `is` on the new name is false
 *   for it;
 * - [build] still returns a template of this class, whose signed event the registry builds as
 *   the new class.
 *
 * The members live here until 3.0.0 so that compiled callers of this class still link; the new
 * class inherits them.
 */
@Deprecated(
    "NIP-82 left the drafts: use com.vitorpamplona.quartz.nip82SoftwareApps.asset.SoftwareAssetEvent instead. Removed in 3.0.0.",
    ReplaceWith("SoftwareAssetEvent", "com.vitorpamplona.quartz.nip82SoftwareApps.asset.SoftwareAssetEvent"),
)
@Immutable
open class SoftwareAssetEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig) {
    fun appId() = tags.appId()

    fun url() = tags.url()

    fun filename() = tags.filename()

    fun mimeType() = tags.mimeType()

    fun hash() = tags.hash()

    fun sizeInBytes() = tags.sizeInBytes()

    fun version() = tags.version()

    fun platforms() = tags.platforms()

    fun minPlatformVersion() = tags.minPlatformVersion()

    fun targetPlatformVersion() = tags.targetPlatformVersion()

    fun supportedNips() = tags.supportedNips()

    fun variant() = tags.variant()

    fun commit() = tags.commit()

    fun minAllowedVersion() = tags.minAllowedVersion()

    fun versionCode() = tags.versionCode()

    fun minAllowedVersionCode() = tags.minAllowedVersionCode()

    fun apkCertificateHashes() = tags.apkCertificateHashes()

    fun webContent() = tags.webContent()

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
