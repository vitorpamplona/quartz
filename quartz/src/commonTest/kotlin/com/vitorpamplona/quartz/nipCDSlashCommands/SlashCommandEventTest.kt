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
package com.vitorpamplona.quartz.nipCDSlashCommands

import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.tags.AddressBookmark
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.SlashCommandEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.inScope
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag
import com.vitorpamplona.quartz.nipCDSlashCommands.installed.InstalledSlashCommandsEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlashCommandEventTest {
    private val signer = NostrSignerInternal(KeyPair())
    private val author = "a".repeat(64)
    private val relay = RelayUrlNormalizer.normalize("wss://relay.example")
    private val other = RelayUrlNormalizer.normalize("wss://other.example")

    /** The definition the spec gives as its example. */
    private val specTags =
        arrayOf(
            arrayOf("d", "8f2c1a"),
            arrayOf("command", "ban"),
            arrayOf("title", "Ban a user"),
            arrayOf("description", "Removes a user. Reply to a message to ban its author."),
            arrayOf("arg", "target", "pubkey", "required", "Who to ban"),
            arrayOf("arg", "reason", "text", "optional", "Why"),
            arrayOf("s", "kind:9"),
            arrayOf("s", "kind:11"),
            arrayOf("s", "tag:h:62af9b0"),
            arrayOf("s", "relay:wss://relay.example"),
        )

    private val inGroup = arrayOf(arrayOf("h", "62af9b0"))

    @Test
    fun readsTheSpecsExample() =
        runTest {
            val event = signer.sign<SlashCommandEvent>(0L, SlashCommandEvent.KIND, specTags, "")
            assertIs<SlashCommandEvent>(event)
            assertEquals("ban", event.command())
            assertEquals("Ban a user", event.title())
            assertEquals("Removes a user. Reply to a message to ban its author.", event.description())
            assertEquals(
                listOf(
                    ArgTag("target", ArgType.PUBKEY, true, "Who to ban"),
                    ArgTag("reason", ArgType.TEXT, false, "Why"),
                ),
                event.args(),
            )
            assertEquals(
                listOf(ScopeTag.OfKind(9), ScopeTag.OfKind(11), ScopeTag.WithTag("h", "62af9b0"), ScopeTag.OnRelay(relay)),
                event.scopes(),
            )
        }

    @Test
    fun buildWritesWhatTheSpecShows() {
        val template =
            SlashCommandEvent.build(
                command = "ban",
                title = "Ban a user",
                description = "Removes a user. Reply to a message to ban its author.",
                args = listOf(ArgTag("target", ArgType.PUBKEY, true, "Who to ban"), ArgTag("reason", ArgType.TEXT, false, "Why")),
                scopes = listOf(ScopeTag.OfKind(9), ScopeTag.OfKind(11), ScopeTag.WithTag("h", "62af9b0"), ScopeTag.OnRelay(relay)),
                dTag = "8f2c1a",
            )
        // The relay goes out normalized, with its slash.
        val expected = specTags.map { it.toList() }.dropLast(1).plusElement(listOf("s", "relay:${relay.url}"))
        assertEquals(expected, template.tags.map { it.toList() })
    }

    @Test
    fun onlyTheLastArgumentMayBeOptionalOrText() {
        val text = ArgTag("a", ArgType.TEXT, true)
        val optional = ArgTag("b", ArgType.WORD, false)
        assertFailsWith<IllegalArgumentException> { SlashCommandEvent.build("x", "X", "x", listOf(text, optional)) }
        assertFailsWith<IllegalArgumentException> { SlashCommandEvent.build("x", "X", "x", listOf(optional, text)) }
        assertFailsWith<IllegalArgumentException> { SlashCommandEvent.build("two words", "X", "x") }
    }

    @Test
    fun enumChoicesFollowTheLabel() {
        val arg = ArgTag("mode", ArgType.ENUM, true, null, listOf("on", "off"))
        assertEquals(listOf("arg", "mode", "enum", "required", "", "on", "off"), arg.toTagArray().toList())
        assertEquals(arg, ArgTag.parse(arg.toTagArray()))
        // Choices apply to enums only.
        assertEquals(emptyList(), ArgTag.parse(arrayOf("arg", "n", "word", "required", "", "on"))?.choices)
    }

    @Test
    fun scopesOfOneTypeAreAlternativesAndTypesMustAllMatch() {
        val scopes = listOf(ScopeTag.OfKind(9), ScopeTag.OfKind(11), ScopeTag.WithTag("h", "62af9b0"), ScopeTag.OnRelay(relay))
        assertTrue(scopes.inScope(9, author, inGroup, setOf(relay)))
        assertTrue(scopes.inScope(11, author, inGroup, setOf(relay, other)))
        assertFalse(scopes.inScope(1, author, inGroup, setOf(relay)))
        assertFalse(scopes.inScope(9, author, emptyArray(), setOf(relay)))
        assertFalse(scopes.inScope(9, author, arrayOf(arrayOf("h", "x")), setOf(relay)))
        assertFalse(scopes.inScope(9, author, inGroup, setOf(other)))
        // Without knowing the relays, the relay scope can't rule it out.
        assertTrue(scopes.inScope(9, author, inGroup, null))
        assertTrue(emptyList<ScopeTag>().inScope(1, author, emptyArray(), emptySet()))
    }

    @Test
    fun tagScopesGroupByName() {
        val scopes = listOf(ScopeTag.WithTag("h", "a"), ScopeTag.WithTag("h", "b"), ScopeTag.WithTag("t"))
        assertTrue(scopes.inScope(1, author, arrayOf(arrayOf("h", "b"), arrayOf("t", "x")), null))
        assertFalse(scopes.inScope(1, author, arrayOf(arrayOf("h", "b")), null))
        assertFalse(scopes.inScope(1, author, arrayOf(arrayOf("h", "b"), arrayOf("t", "")), null))
    }

    @Test
    fun scopeValuesKeepTheirColonsAndUnknownScopesNeverMatch() {
        assertEquals(ScopeTag.WithTag("a", "34550:$author:x"), ScopeTag.parse("tag:a:34550:$author:x"))
        assertEquals(ScopeTag.WithTag("h"), ScopeTag.parse("tag:h"))
        assertEquals(ScopeTag.ByAuthor(author), ScopeTag.parse("author:$author"))
        val unknown = ScopeTag.parse("moon:full")
        assertEquals(ScopeTag.Unknown("moon:full"), unknown)
        assertFalse(listOf(unknown).inScope(1, author, emptyArray(), null))
        assertFalse(listOf(ScopeTag.parse("kind:nine")).inScope(9, author, emptyArray(), null))
        assertTrue(listOf(ScopeTag.ByAuthor(author)).inScope(1, author, emptyArray(), null))
        assertFalse(listOf(ScopeTag.ByAuthor(author)).inScope(1, "b".repeat(64), emptyArray(), null))
    }

    @Test
    fun aNoteInvokesTheCommandsItNamesAndIsInTheScopeOf() =
        runTest {
            val ping = signer.sign(SlashCommandEvent.build("ping", "Ping", "Answers", scopes = listOf(ScopeTag.OfKind(1))))
            assertTrue(ping.isInvokedBy(signer.sign(TextNoteEvent.build("/ping"))))
            assertTrue(ping.isInvokedBy(signer.sign(TextNoteEvent.build(SlashCommandInvocation("ping", ping.pubKey).toContent()))))
            assertFalse(ping.isInvokedBy(signer.sign(TextNoteEvent.build(SlashCommandInvocation("ping", author).toContent()))))
            assertFalse(ping.isInvokedBy(signer.sign(TextNoteEvent.build(" /ping"))))
            assertFalse(ping.isInvokedBy(signer.sign(TextNoteEvent.build("/pong"))))
        }

    @Test
    fun installedListKeepsPublicAndPrivateEntries() =
        runTest {
            val ban = AddressBookmark(SlashCommandEvent.createAddress(author, "8f2c1a"), relay)
            val ping = AddressBookmark(SlashCommandEvent.createAddress(author, "ping"))

            val first = InstalledSlashCommandsEvent.create(ban, isPrivate = false, signer = signer)
            assertEquals(listOf("a", "31992:$author:8f2c1a", relay.url), first.tags.single().toList())

            val both = InstalledSlashCommandsEvent.add(first, ping, isPrivate = true, signer = signer)
            assertEquals(listOf(ban.address), both.publicInstalledSlashCommands().map { it.address })
            assertEquals(listOf(ping.address), both.privateInstalledSlashCommands(signer)?.map { it.address })
            assertNull(both.privateInstalledSlashCommands(NostrSignerInternal(KeyPair())))

            val removed = InstalledSlashCommandsEvent.remove(both, ping.address, signer)
            assertEquals(emptyList(), removed.privateInstalledSlashCommands(signer))
            assertEquals(1, removed.publicInstalledSlashCommands().size)
        }
}
