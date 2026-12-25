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
package com.vitorpamplona.quartz.nip01Core.relay.server

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.AuthMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.server.policies.OptionalAuthPolicy
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerSync
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.sqlite.EventStore
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip42RelayAuth.RelayAuthEvent
import com.vitorpamplona.quartz.nip70ProtectedEvts.tags.ProtectedTag
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * NIP-70: an event tagged `["-"]` is published only by its author. The relay rejects it unless
 * the connection authenticated (NIP-42) as that author, whatever the policy stack allows, and
 * rejects a NIP-18 repost (kind 6 or 16) that embeds one, whoever publishes it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NostrServerProtectedEventsTest {
    private val author = NostrSignerSync()
    private val someoneElse = NostrSignerSync()
    private val relayUrl = NormalizedRelayUrl("wss://relay.example.com/")

    private fun note(
        protected: Boolean,
        kind: Int = 1,
    ): Event =
        author.sign(
            TimeUtils.now(),
            kind,
            if (protected) arrayOf(ProtectedTag.assemble()) else emptyArray(),
            "hello members of the secret group",
        )

    // A repost as NIP-18 lays it out, with [content] as given: the builders leave a protected
    // event out of it, so a repost that embeds one is signed by hand.
    private fun repost(
        reposter: NostrSignerSync,
        kind: Int,
        of: Event,
        content: String = of.toJson(),
    ): Event =
        reposter.sign(
            TimeUtils.now(),
            kind,
            arrayOf(arrayOf("e", of.id), arrayOf("p", of.pubKey), arrayOf("k", of.kind.toString())),
            content,
        )

    private class Connection(
        val server: NostrServer,
    ) {
        val messages = mutableListOf<String>()
        val session = server.connect { messages.add(it) }
        val challenge = (OptimizedJsonMapper.fromJsonToMessage(messages[0]) as AuthMessage).challenge

        fun oks() = messages.filter { it.startsWith("[\"OK\"") }
    }

    // OptionalAuthPolicy sends a challenge and lets anyone write: the NIP-70 rule is the only gate.
    private fun TestScope.connect() =
        Connection(
            NostrServer(
                store = EventStore(null),
                policyBuilder = { OptionalAuthPolicy(relayUrl) },
                parentContext = UnconfinedTestDispatcher(testScheduler),
            ),
        )

    private suspend fun Connection.authAs(signer: NostrSignerSync) {
        val auth: RelayAuthEvent =
            signer.sign(
                TimeUtils.now(),
                RelayAuthEvent.KIND,
                arrayOf(arrayOf("relay", relayUrl.url), arrayOf("challenge", challenge)),
                "",
            )
        session.receive(OptimizedJsonMapper.toJson(AuthCmd(auth)))
    }

    private suspend fun Connection.publish(event: Event): String {
        val before = oks().size
        session.receive("""["EVENT",${event.toJson()}]""")
        return oks().drop(before).single()
    }

    @Test
    fun anUnprotectedEventNeedsNoAuth() =
        runTest {
            val c = connect()
            assertTrue(c.publish(note(protected = false)).contains(",true,"))
            c.server.close()
        }

    @Test
    fun aProtectedEventIsRejectedBeforeAuth() =
        runTest {
            val c = connect()
            val ok = c.publish(note(protected = true))
            assertTrue(ok.contains(",false,\"auth-required:"), ok)
            c.server.close()
        }

    @Test
    fun theAuthorCanPublishTheirProtectedEventAfterAuth() =
        runTest {
            val c = connect()
            c.authAs(author)
            assertTrue(c.oks().single().contains(",true,"))

            assertTrue(c.publish(note(protected = true)).contains(",true,"))
            c.server.close()
        }

    @Test
    fun someoneElseCannotRepublishIt() =
        runTest {
            val c = connect()
            c.authAs(someoneElse)
            assertEquals(1, c.oks().size)

            val ok = c.publish(note(protected = true))
            assertTrue(ok.contains(",false,\"auth-required:"), ok)
            c.server.close()
        }

    @Test
    fun aRepostEmbeddingAProtectedNoteIsRejected() =
        runTest {
            val c = connect()
            val ok = c.publish(repost(someoneElse, RepostEvent.KIND, note(protected = true)))
            assertTrue(ok.contains(",false,\"invalid: a repost must not embed a protected event\""), ok)
            c.server.close()
        }

    @Test
    fun aGenericRepostEmbeddingAProtectedEventIsRejected() =
        runTest {
            val c = connect()
            val ok = c.publish(repost(someoneElse, GenericRepostEvent.KIND, note(protected = true, kind = 30023)))
            assertTrue(ok.contains(",false,\"invalid:"), ok)
            c.server.close()
        }

    @Test
    fun authenticatingDoesNotLetARepostEmbedIt() =
        runTest {
            // Summarily: not even the protected event's author may publish a repost embedding it.
            val c = connect()
            c.authAs(author)
            assertTrue(c.oks().single().contains(",true,"))

            for (kind in listOf(RepostEvent.KIND, GenericRepostEvent.KIND)) {
                val ok = c.publish(repost(author, kind, note(protected = true)))
                assertTrue(ok.contains(",false,\"invalid:"), ok)
            }
            c.server.close()
        }

    @Test
    fun anEmbeddedCopyWithoutItsSignatureStillCounts() =
        runTest {
            val c = connect()
            val stripped = """{"pubkey":"${author.pubKey}","kind":1,"tags":[["-"]],"content":"hello members of the secret group"}"""
            val ok = c.publish(repost(someoneElse, RepostEvent.KIND, note(protected = true), content = stripped))
            assertTrue(ok.contains(",false,\"invalid:"), ok)
            c.server.close()
        }

    @Test
    fun aBrokenCopyThatLooksProtectedStillCounts() =
        runTest {
            // Breaking the copy so it no longer parses as an event must not get it past the check:
            // a lenient client may still show it.
            val c = connect()
            val base = """"pubkey":"${author.pubKey}","kind":1,"content":"hello members of the secret group""""
            val broken =
                listOf(
                    """{$base,"tags":[["-"],null]}""",
                    """{"kind":"1","pubkey":"${author.pubKey}","tags":[["-"]],"content":"x"}""",
                    """{$base,"tags":[["-"]]} trailing""",
                    """{$base,"tags":{"0":["-"]}}""",
                    """{$base,"tags":[[ "\u002D" ]]}""",
                )
            for (kind in listOf(RepostEvent.KIND, GenericRepostEvent.KIND)) {
                for (content in broken) {
                    val ok = c.publish(repost(someoneElse, kind, note(protected = true), content = content))
                    assertTrue(ok.contains(",false,\"invalid:"), "$kind $content: $ok")
                }
            }
            c.server.close()
        }

    @Test
    fun aRepostEmbeddingAnUnprotectedEventIsAccepted() =
        runTest {
            val c = connect()
            for (kind in listOf(RepostEvent.KIND, GenericRepostEvent.KIND)) {
                val ok = c.publish(repost(someoneElse, kind, note(protected = false)))
                assertTrue(ok.contains(",true,"), ok)
            }
            c.server.close()
        }

    @Test
    fun aRepostOfAProtectedEventThatDoesNotEmbedItIsAccepted() =
        runTest {
            // What NIP-70 asks of a repost of a protected event: point at it, don't carry it.
            val c = connect()
            for (kind in listOf(RepostEvent.KIND, GenericRepostEvent.KIND)) {
                val ok = c.publish(repost(someoneElse, kind, note(protected = true), content = ""))
                assertTrue(ok.contains(",true,"), ok)
            }
            c.server.close()
        }

    @Test
    fun quartzsOwnRepostBuildersAreAccepted() =
        runTest {
            val c = connect()
            val protectedNote = note(protected = true)
            val built =
                listOf(
                    someoneElse.sign(RepostEvent.build(EventHintBundle(protectedNote))),
                    someoneElse.sign(GenericRepostEvent.build(EventHintBundle(protectedNote))),
                )
            built.forEach { assertTrue(c.publish(it).contains(",true,"), it.toJson()) }
            c.server.close()
        }

    @Test
    fun malformedRepostContentEmbedsNothing() =
        runTest {
            val c = connect()
            val protectedNote = note(protected = true)
            val contents = listOf("   ", "not json", "{", "[]", "[[\"-\"]]", "{}", "{\"tags\":[]}", "{\"tags\":\"-\"}", "\"[[\\\"-\\\"]]\"")
            for (kind in listOf(RepostEvent.KIND, GenericRepostEvent.KIND)) {
                for (content in contents) {
                    val ok = c.publish(repost(someoneElse, kind, protectedNote, content = content))
                    assertTrue(ok.contains(",true,"), "$kind $content: $ok")
                }
            }
            c.server.close()
        }

    @Test
    fun otherKindsMayCarryAProtectedEventsJson() =
        runTest {
            // Only NIP-18's reposts embed an event; a note quoting the JSON is just text.
            val c = connect()
            val quoting = someoneElse.sign<Event>(TimeUtils.now(), 1, emptyArray(), note(protected = true).toJson())
            assertTrue(c.publish(quoting).contains(",true,"))
            c.server.close()
        }

    @Test
    fun ingestStaysTrusted() =
        runTest {
            val c = connect()
            val outcome = CompletableDeferred<IEventStore.InsertOutcome>()
            c.server.ingest(repost(someoneElse, RepostEvent.KIND, note(protected = true))) { outcome.complete(it) }
            assertIs<IEventStore.InsertOutcome.Accepted>(outcome.await())
            c.server.close()
        }
}
