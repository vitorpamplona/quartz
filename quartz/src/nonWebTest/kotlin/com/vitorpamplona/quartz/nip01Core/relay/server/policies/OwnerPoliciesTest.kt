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
package com.vitorpamplona.quartz.nip01Core.relay.server.policies

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.ClosedMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.CountMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EoseMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.EventMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.NostrServer
import com.vitorpamplona.quartz.nip01Core.relay.server.RelaySession
import com.vitorpamplona.quartz.nip01Core.relay.server.SessionSink
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.pTag
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapRequestEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The three relays of one person's server, each through a real [NostrServer] session: the public
 * inbox that takes mentions only from the owner's web of trust, the DM relay only the owner
 * reads, and the private relay only the owner writes and reads.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnerPoliciesTest {
    private val url = NormalizedRelayUrl("wss://me.example.com/")
    private val owner = NostrSignerSync()
    private val friend = NostrSignerSync()
    private val stranger = NostrSignerSync()
    private val zapService = NostrSignerSync()

    private class Client(
        val session: RelaySession,
        val frames: MutableList<Message>,
    ) {
        suspend fun publish(event: Event): OkMessage {
            session.receive(EventCmd(event).toJson())
            return frames.filterIsInstance<OkMessage>().last { it.eventId == event.id }
        }

        /** The ids a REQ for [filter] returned, or null when the relay CLOSED it. */
        suspend fun read(
            subId: String,
            filter: Filter,
        ): List<String>? {
            val from = frames.size
            session.receive("""["REQ","$subId",${OptimizedJsonMapper.toJson(filter)}]""")
            val answer = frames.drop(from)
            if (answer.any { it is ClosedMessage && it.subId == subId }) return null
            assertTrue(answer.any { it is EoseMessage && it.subId == subId }, "answered: $answer")
            return answer.filterIsInstance<EventMessage>().map { it.event.id }
        }

        suspend fun count(subId: String): Boolean {
            session.receive("""["COUNT","$subId",{}]""")
            return frames.any { it is CountMessage && it.queryId == subId }
        }

        suspend fun signIn(
            signer: NostrSignerSync,
            relay: NormalizedRelayUrl,
        ) {
            val challenge = frames.filterIsInstance<AuthMessage>().first().challenge
            session.receive(AuthCmd(signer.sign(RelayAuthEvent.build(relay, challenge))).toJson())
        }
    }

    private fun TestScope.server(policy: () -> IRelayPolicy) = NostrServer(EventStore(null), policyBuilder = policy, parentContext = UnconfinedTestDispatcher(testScheduler))

    private fun NostrServer.client(): Client {
        val frames = mutableListOf<Message>()
        return Client(connect(SessionSink.of { frames.add(OptimizedJsonMapper.fromJsonToMessage(it)) }), frames)
    }

    private fun mention(
        from: NostrSignerSync,
        text: String = "hi",
    ) = from.sign(TextNoteEvent.build(text) { pTag(PTag(owner.pubKey)) })

    private fun zapFrom(sender: NostrSignerSync): ZapReceiptEvent {
        val request = sender.sign(ZapRequestEvent.build(PTag(owner.pubKey), emptySet(), "", ZapReceiptEvent.ZapType.PUBLIC))
        return zapService.sign(ZapReceiptEvent.build(request, bolt11 = "lnbc1"))
    }

    private fun inbox() = VerifyPolicy + OwnerInboxPolicy(owner.pubKey, isTrusted = { it == friend.pubKey })

    @Test
    fun theInboxTakesTheOwnerAndTrustedMentionsOnly() =
        runTest {
            server(::inbox).use { server ->
                val c = server.client()
                assertTrue(c.publish(owner.sign(TextNoteEvent.build("my post"))).success, "the owner always writes")
                assertTrue(c.publish(mention(friend)).success, "a trusted mention")

                val spam = c.publish(mention(stranger))
                assertFalse(spam.success)
                assertTrue(spam.message.startsWith("restricted:"), spam.message)

                assertFalse(c.publish(friend.sign(TextNoteEvent.build("not about the owner"))).success, "a trusted author's note that doesn't tag the owner")
                assertFalse(c.publish(GiftWrapEvent.create(mention(friend), owner.pubKey)).success, "wraps go to the DM relay")

                assertEquals(2, c.read("all", Filter())?.size, "anyone reads")
            }
        }

    @Test
    fun aZapIsJudgedByWhoSentIt() =
        runTest {
            server(::inbox).use { server ->
                val c = server.client()
                assertTrue(c.publish(zapFrom(friend)).success, "the zap service signs, the trusted friend sent it")
                assertFalse(c.publish(zapFrom(stranger)).success)

                // A receipt whose request claims the friend but isn't signed by them.
                val real = zapFrom(friend).zapRequest!!
                val forged = ZapRequestEvent(real.id, friend.pubKey, real.createdAt, real.tags, "changed", real.sig)
                val receipt = zapService.sign(ZapReceiptEvent.build(forged, bolt11 = "lnbc1"))
                assertFalse(c.publish(receipt).success, "the embedded request's signature is checked")
            }
        }

    @Test
    fun theInboxTakesDeletionsTheHookApproves() =
        runTest {
            val policy = { VerifyPolicy + OwnerInboxPolicy(owner.pubKey, isTrusted = { false }, acceptDeletion = { it.pubKey == stranger.pubKey }) }
            server(policy).use { server ->
                val c = server.client()
                val note = stranger.sign(TextNoteEvent.build("x"))
                assertTrue(c.publish(stranger.sign(DeletionRequestEvent.build(listOf(note)))).success)
                assertFalse(c.publish(friend.sign(DeletionRequestEvent.build(listOf(note)))).success)
            }
        }

    @Test
    fun theDmRelayTakesWrapsForTheOwnerFromAnyoneAndOnlyTheOwnerReads() =
        runTest {
            server { VerifyPolicy + OptionalAuthPolicy(url) + OwnerDmPolicy(owner.pubKey) }.use { server ->
                val sender = server.client()
                val wrap = GiftWrapEvent.create(mention(stranger), owner.pubKey)
                assertTrue(sender.publish(wrap).success, "any sender: wraps hide who it is")
                assertFalse(sender.publish(GiftWrapEvent.create(mention(stranger), friend.pubKey)).success, "a wrap for someone else")
                assertFalse(sender.publish(mention(friend)).success, "not a wrap")
                assertTrue(sender.publish(owner.sign(DeletionRequestEvent.build(listOf(wrap)))).success, "the owner deletes a received wrap")

                assertEquals(null, sender.read("dms", Filter(kinds = listOf(GiftWrapEvent.KIND))), "nobody signed in")
                assertFalse(sender.count("c1"))
                sender.signIn(stranger, url)
                assertEquals(null, sender.read("dms2", Filter(kinds = listOf(GiftWrapEvent.KIND))), "signed in as someone else")

                val me = server.client()
                me.signIn(owner, url)
                assertEquals(emptyList(), me.read("dms", Filter(kinds = listOf(GiftWrapEvent.KIND))), "the owner's kind 5 removed it")
                assertTrue(me.count("c1"))
            }
        }

    @Test
    fun thePrivateRelayIsTheOwnersAlone() =
        runTest {
            server { VerifyPolicy + OptionalAuthPolicy(url) + OwnerOnlyPolicy(owner.pubKey) }.use { server ->
                val c = server.client()
                val draft = owner.sign(TextNoteEvent.build("private"))
                val refused = c.publish(draft)
                assertFalse(refused.success, "even the owner's own event waits for the owner to sign in")
                assertTrue(refused.message.startsWith("auth-required:"), refused.message)
                assertEquals(null, c.read("r", Filter()))

                c.signIn(owner, url)
                assertTrue(c.publish(draft).success)
                assertTrue(c.publish(GiftWrapEvent.create(draft, owner.pubKey)).success, "the owner's own wraps, signed by a throwaway key")
                assertEquals(2, c.read("r2", Filter())?.size)

                val other = server.client()
                other.signIn(friend, url)
                assertFalse(other.publish(friend.sign(TextNoteEvent.build("let me in"))).success)
                assertEquals(null, other.read("r", Filter()))
            }
        }
}
