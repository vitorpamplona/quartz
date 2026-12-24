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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.experimental.clink.debits.DebitRequest
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.experimental.clink.manage.ManageRequest
import com.vitorpamplona.quartz.experimental.clink.manage.ManageResponse
import com.vitorpamplona.quartz.experimental.clink.offers.OfferReceipt
import com.vitorpamplona.quartz.experimental.clink.offers.OfferRequest
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.core.OptimizedSerializable
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerMessage
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerRequest
import com.vitorpamplona.quartz.nip46RemoteSigner.BunkerResponse
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.GetBalanceMethod
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Notification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.utils.EventFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class KindRegistryTest {
    /**
     * Every Quartz module installs itself with no call from the app: by class name on the JVM,
     * ServiceLoader on Android, `@EagerInitialization` on Native, JS and Wasm. If a Kotlin release
     * drops that annotation, this is the test that says so.
     */
    @Test
    fun everyQuartzModuleInstallsItself() {
        val installed = KindRegistry.modules.map { it::class.simpleName }.toSet()
        val expected =
            setOf(
                "CoreKindModule",
                "NipsKindModule",
                "CashuKindModule",
                "CommunityKindModule",
                "BuzzKindModule",
                "ConcordKindModule",
                "MarmotKindModule",
                "ContextVmKindModule",
                "OpenAgentsKindModule",
                "SignerKindModule",
                "ExperimentalKindModule",
            )
        assertEquals(expected, installed)
    }

    /** The messages `core`'s mappers used to name now come from their modules' [KindModule.jsonCodecs]. */
    @Test
    fun everyModuleMessageHasACodec() {
        val types =
            listOf(
                BunkerMessage::class,
                BunkerRequest::class,
                BunkerResponse::class,
                Request::class,
                Response::class,
                Notification::class,
                OfferRequest::class,
                OfferResponse::class,
                OfferReceipt::class,
                DebitRequest::class,
                DebitResponse::class,
                ManageRequest::class,
                ManageResponse::class,
            )
        types.forEach { assertNotNull(KindRegistry.jsonCodec(it), "no codec for $it") }

        val all = KindRegistry.modules.flatMap { module -> module.jsonCodecs.map { it.type } }
        assertEquals(all.size, all.toSet().size, "a type has two codecs")
    }

    @Test
    fun aModuleMessageRoundTripsThroughTheMapper() {
        val json = OptimizedJsonMapper.toJson(GetBalanceMethod())
        assertIs<GetBalanceMethod>(OptimizedJsonMapper.fromJsonTo<Request>(json))
    }

    private class UnregisteredMessage : OptimizedSerializable

    @Test
    fun aTypeNoModuleRegistersFailsWithIllegalArgument() {
        assertFailsWith<IllegalArgumentException> { OptimizedJsonMapper.toJson(UnregisteredMessage()) }
        assertFailsWith<IllegalArgumentException> { OptimizedJsonMapper.fromJsonTo<UnregisteredMessage>("{}") }
    }

    @Test
    fun aKindFromAnotherModuleParsesTyped() {
        assertIs<TextNoteEvent>(EventFactory.create<Event>("0", "0", 0L, TextNoteEvent.KIND, emptyArray(), "", ""))
    }

    /** One owner per kind: a second owner would be silently ignored, so Quartz's own modules must never collide. */
    @Test
    fun noKindHasTwoOwners() {
        val owned = KindRegistry.modules.flatMap { it.kinds.toList() }
        val twice = owned.groupBy { it }.filterValues { it.size > 1 }.keys
        assertTrue(twice.isEmpty(), "kinds owned by more than one module: $twice")
    }

    /** A claim with no owner would build nothing for the tags it rejects; every claimed kind has an owner. */
    @Test
    fun everyClaimedKindHasAnOwner() {
        val owned = KindRegistry.modules.flatMap { it.kinds.toList() }.toSet()
        val orphan = KindRegistry.modules.flatMap { it.claims.toList() }.filter { it !in owned }
        assertTrue(orphan.isEmpty(), "claimed kinds no module owns: $orphan")
    }

    /** What each module's [KindModule.kinds] lists is what its [KindModule.create] builds, and nothing else. */
    @Test
    fun eachModuleBuildsExactlyTheKindsItLists() {
        KindRegistry.modules.forEach { module ->
            val listed = module.kinds.toSet()
            listed.forEach { kind ->
                assertTrue(module.create("0", "0", 0L, kind, emptyArray(), "", "") != null, "${module::class.simpleName} lists $kind but builds nothing")
            }
            (0..65535).filter { it !in listed }.forEach { kind ->
                assertTrue(module.create("0", "0", 0L, kind, emptyArray(), "", "") == null, "${module::class.simpleName} builds $kind without listing it")
            }
        }
    }
}
