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
@file:Suppress("DEPRECATION") // the draft names are the subject

package com.vitorpamplona.quartz.experimental.nip82SoftwareApps

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.name
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.summary
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.tags.NameTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.tags.VersionCodeTag
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.version
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.isNip82SoftwareRelease
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.release.tags.ReleaseChannel
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.Nip82VersionComparator
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.shared.Platform
import com.vitorpamplona.quartz.experimental.walletScrutiny.assetBundle.AssetBundleEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import com.vitorpamplona.quartz.nip82SoftwareApps.application.SoftwareApplicationEvent as GraduatedSoftwareApplicationEvent
import com.vitorpamplona.quartz.nip82SoftwareApps.asset.SoftwareAssetEvent as GraduatedSoftwareAssetEvent
import com.vitorpamplona.quartz.nip82SoftwareApps.shared.Nip82VersionComparator as GraduatedNip82VersionComparator
import com.vitorpamplona.quartz.nip82SoftwareApps.shared.Platform as GraduatedPlatform

/**
 * NIP-82's draft names, `experimental.nip82SoftwareApps`, after the classes graduated to
 * `nip82SoftwareApps`: what code written against the draft names still gets until 3.0.0.
 */
class DraftNip82NamesTest {
    private val id = "a".repeat(64)
    private val hash = "b".repeat(64)

    private fun parse(
        kind: Int,
        tags: Array<Array<String>>,
    ) = EventFactory.create<Event>(id, id, 1L, kind, tags, "content", id)

    @Test
    fun theRegistryBuildsTheGraduatedClassesWhichAreStillTheDraftOnes() {
        val app = parse(SoftwareApplicationEvent.KIND, arrayOf(arrayOf("d", "com.example"), arrayOf("name", "Example")))
        assertIs<GraduatedSoftwareApplicationEvent>(app)
        assertIs<SoftwareApplicationEvent>(app)
        assertEquals("Example", app.name())

        val asset = parse(SoftwareAssetEvent.KIND, arrayOf(arrayOf("x", hash), arrayOf("version", "1.0")))
        assertIs<GraduatedSoftwareAssetEvent>(asset)
        assertIs<SoftwareAssetEvent>(asset)
        assertEquals("1.0", asset.version())
    }

    @Test
    fun aWhenOverTheDraftClassesStillMatches() {
        val events = listOf(parse(32267, emptyArray()), parse(3063, emptyArray()))
        val names =
            events.map {
                when (it) {
                    is SoftwareApplicationEvent -> "app"
                    is SoftwareAssetEvent -> "asset"
                    else -> "other"
                }
            }
        assertEquals(listOf("app", "asset"), names)
    }

    @Test
    fun theDraftConstructorBuildsTheDraftClassOnly() {
        val app = SoftwareApplicationEvent(id, id, 1L, arrayOf(arrayOf("summary", "s")), "", id)
        assertEquals("s", app.summary())
        assertFalse((app as Event) is GraduatedSoftwareApplicationEvent)
    }

    @Test
    fun theDraftBuildersStillWriteTheSameTags() {
        val template = SoftwareApplicationEvent.build("com.example", "Example")
        assertEquals(32267, template.kind)
        assertEquals("Example", template.tags.name())
        assertEquals(GraduatedSoftwareApplicationEvent.build("com.example", "Example", createdAt = template.createdAt).tags.map { it.toList() }, template.tags.map { it.toList() })
    }

    @Test
    fun theDraftCodecsAndConstantsForward() {
        assertEquals("name", NameTag.TAG_NAME)
        assertEquals("x", NameTag.parse(arrayOf("name", "x")))
        assertEquals(listOf("name", "y"), NameTag.assemble("y").toList())
        assertEquals(42L, VersionCodeTag.parse(arrayOf("version_code", "42")))
        assertEquals(GraduatedPlatform.LINUX_X86_64, Platform.LINUX_X86_64)
        assertEquals("main", ReleaseChannel.MAIN)
        assertEquals(GraduatedNip82VersionComparator.compare("1.0.0-rc1", "1.0.0"), Nip82VersionComparator.compare("1.0.0-rc1", "1.0.0"))
        assertTrue(Nip82VersionComparator.compare("1.0.1", "1.0.0") > 0)
    }

    @Test
    fun theDraftReleaseReadersStillWork() {
        val release = parse(ReleaseArtifactSetEvent.KIND, arrayOf(arrayOf("d", "a@1"), arrayOf("i", "a"), arrayOf("version", "1"), arrayOf("e", hash)))
        assertTrue(release.isNip82SoftwareRelease())
        assertIs<ReleaseArtifactSetEvent>(release)
        assertEquals(listOf(hash), release.assets().map { it.eventId })
    }

    @Test
    fun releasesBuildFromAssetsOfEitherName() {
        val app = ATag(32267, id, "com.example", null)
        val draft = SoftwareAssetEvent(hash, id, 1L, arrayOf(arrayOf("f", "linux-x86_64")), "", id)
        val graduated = GraduatedSoftwareAssetEvent(hash, id, 1L, arrayOf(arrayOf("f", "linux-x86_64")), "", id)
        val fromDraft = ReleaseArtifactSetEvent.buildSoftwareRelease(app, "1", "main", listOf(EventHintBundle(draft)))
        val fromGraduated = ReleaseArtifactSetEvent.buildSoftwareRelease(app, "1", "main", listOf(EventHintBundle(graduated)))
        assertEquals(fromGraduated.tags.map { it.toList() }, fromDraft.tags.map { it.toList() })

        // Lists and bundles typed with either class fit, as 3.0.0's graduated-only bound will.
        val draftList: List<EventHintBundle<SoftwareAssetEvent>> = listOf(EventHintBundle(draft))
        val graduatedList: List<EventHintBundle<GraduatedSoftwareAssetEvent>> = listOf(EventHintBundle(graduated))
        val appEvent = GraduatedSoftwareApplicationEvent(hash, id, 1L, arrayOf(arrayOf("d", "com.example")), "", id)
        val appBundle: EventHintBundle<GraduatedSoftwareApplicationEvent> = EventHintBundle(appEvent)
        val fromTyped = ReleaseArtifactSetEvent.buildSoftwareRelease(app, "1", "main", draftList)
        val fromTypedGraduated = ReleaseArtifactSetEvent.buildSoftwareRelease(appBundle, "1", "main", graduatedList)
        assertEquals(fromDraft.tags.map { it.toList() }, fromTyped.tags.map { it.toList() })
        assertEquals(fromDraft.tags.map { it.toList() }, fromTypedGraduated.tags.map { it.toList() })
    }

    @Test
    fun aBundleRegistersAnAssetOfEitherName() {
        val bundle = AssetBundleEvent(id, id, 1L, arrayOf(arrayOf("x", hash)), "", id)
        val draft = SoftwareAssetEvent(id, id, 1L, arrayOf(arrayOf("x", hash)), "", id)
        val graduated = GraduatedSoftwareAssetEvent(id, id, 1L, arrayOf(arrayOf("x", hash)), "", id)
        assertTrue(bundle.registers(graduated))
        assertTrue(bundle.registers(draft))
    }
}
