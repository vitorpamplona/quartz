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
package com.vitorpamplona.quartz.experimental.nip82SoftwareApps

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.platforms
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.urls
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.catalogRelays.AppCatalogRelayListEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.isNip82SoftwareRelease
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.AssetMimeType
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.Platform
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip51Lists.appCurationSet.AppCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayInfo
import com.vitorpamplona.quartz.nip65RelayList.tags.AdvertisedRelayType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** NIP-82 as merged, where it differs from the drafts. */
class Nip82MergedSpecTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val zapstore = RelayUrlNormalizer.normalize("wss://relay.zapstore.dev")
    private val example = RelayUrlNormalizer.normalize("wss://relay.example.com")
    private val hidden = RelayUrlNormalizer.normalize("wss://hidden.example.com")

    private fun app(
        id: String,
        kind: Int = SoftwareApplicationEvent.KIND,
    ) = AddressBookmark(Address(kind, "a".repeat(64), id))

    @Test
    fun aReleaseNamesItsAppByItsIdOnly() =
        runTest {
            val asset =
                signer.sign(
                    SoftwareAssetEvent.build("com.example.app", AssetMimeType.ANDROID_APK, "b".repeat(64), "1.0") {
                        urls(listOf("https://a.example/app.apk", "https://b.example/app.apk"))
                        platforms(listOf(Platform.ANDROID_ARM64_V8A, Platform.ANDROID_X86_64))
                    },
                )
            assertEquals(listOf("https://a.example/app.apk", "https://b.example/app.apk"), asset.urls())
            assertEquals("https://a.example/app.apk", asset.url())

            val release = signer.sign(ReleaseArtifactSetEvent.buildSoftwareRelease("com.example.app", "1.0", "main", listOf(EventHintBundle(asset)), "Notes"))
            assertTrue(release.isNip82SoftwareRelease())
            assertNull(release.app())
            assertEquals("com.example.app@1.0", release.dTag())
            assertEquals(asset.platforms(), release.platforms())
            assertEquals(Address(SoftwareApplicationEvent.KIND, signer.pubKey, "com.example.app"), release.appAddress())
        }

    @Test
    fun aCurationSetHasAPlatformAndPrivateApps() =
        runTest {
            val set =
                AppCurationSetEvent.create(
                    title = "Mine",
                    platforms = listOf(Platform.ANDROID_ARM64_V8A),
                    publicApps = listOf(app("public")),
                    privateApps = listOf(app("private")),
                    signer = signer,
                )
            assertEquals(listOf(Platform.ANDROID_ARM64_V8A), set.platforms())
            assertEquals(listOf("public"), set.apps().map { it.address.dTag })
            assertEquals(listOf("private"), set.privateApps(signer)?.map { it.address.dTag })
            assertNull(set.privateApps(NostrSignerInternal(KeyPair())))

            val more = AppCurationSetEvent.add(set, app("another"), isPrivate = true, signer = signer)
            assertEquals(listOf("private", "another"), more.privateApps(signer)?.map { it.address.dTag })
            val fewer = AppCurationSetEvent.removePrivate(more, app("private"), signer)
            assertEquals(listOf("another"), fewer.privateApps(signer)?.map { it.address.dTag })
            assertEquals(1, fewer.apps().size)
        }

    @Test
    fun onlyApplicationsBelongInACurationSet() =
        runTest {
            val set = AppCurationSetEvent.create(title = "x", apps = listOf(app("app"), app("note", 30023)), signer = signer)
            assertEquals(listOf("app"), set.apps().map { it.address.dTag })
            assertEquals(listOf(app("app").toTag()), set.appAddressIds())
        }

    @Test
    fun catalogRelaysHaveMarkersAndPrivateEntries() =
        runTest {
            val list =
                AppCatalogRelayListEvent.create(
                    publicRelays = listOf(AdvertisedRelayInfo(zapstore, AdvertisedRelayType.BOTH), AdvertisedRelayInfo(example, AdvertisedRelayType.READ)),
                    privateRelays = listOf(AdvertisedRelayInfo(hidden, AdvertisedRelayType.WRITE)),
                    signer = signer,
                )
            assertEquals(listOf(listOf("r", zapstore.url), listOf("r", example.url, "read")), list.tags.map { it.toList() })
            assertEquals(listOf(zapstore, example), list.publicReadRelays())
            assertEquals(listOf(zapstore, example), list.readRelays(signer))
            assertEquals(listOf(zapstore, hidden), list.writeRelays(signer))
            assertNull(list.privateRelays(NostrSignerInternal(KeyPair())))

            val updated =
                AppCatalogRelayListEvent.updateRelayList(
                    list,
                    publicRelays = listOf(AdvertisedRelayInfo(example, AdvertisedRelayType.BOTH)),
                    privateRelays = emptyList(),
                    signer = signer,
                )
            assertEquals(listOf(example), updated.readRelays(signer))
            assertEquals(emptyList(), updated.privateRelays(signer))
        }
}
