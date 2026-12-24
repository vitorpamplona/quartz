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

import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.nip19Bech32.entities.NEvent
import com.vitorpamplona.quartz.nip19Bech32.entities.NNote
import com.vitorpamplona.quartz.nip19Bech32.entities.NProfile
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.ArgValue
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.bind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SlashCommandInvocationTest {
    private val key = "3bf0c63fcb93463407af97a5e5ee64fa883d107ef9e558472c4eb9aaaefa459d"
    private val npub = key.hexToByteArray().toNpub()
    private val relay = RelayUrlNormalizer.normalize("wss://relay.example")

    private val ban =
        listOf(
            ArgTag("target", ArgType.PUBKEY, true),
            ArgTag("reason", ArgType.TEXT, false),
        )

    private fun parse(content: String) = SlashCommandInvocation.parse(content)

    private fun value(
        type: ArgType,
        raw: String,
        vararg choices: String,
    ) = ArgValue.parse(ArgTag("x", type, true, null, choices.toList()), raw)

    @Test
    fun readsTheTriggerAndItsQualifier() {
        assertEquals(SlashCommandInvocation("ban", null, "$npub spam", 4), parse("/ban $npub spam"))
        for (qualifier in listOf("nostr:$npub", npub)) {
            val invocation = assertNotNull(parse("/ban@$qualifier nostr:$npub spam"))
            assertEquals("ban", invocation.command)
            assertEquals(key, invocation.executor)
            assertEquals("nostr:$npub spam", invocation.argumentText)
            assertEquals("/ban@$qualifier".length, invocation.triggerLength)
        }
        assertEquals("/ban", parse("/ban")?.toContent())
        assertEquals("/ban@nostr:$npub", parse("/ban@$npub")?.toContent())
    }

    @Test
    fun theQualifierEndsWhereBech32Does() {
        // A newline, or any character out of the set, ends the key.
        assertEquals(key, parse("/ban@nostr:$npub\nspam")?.executor)
        assertEquals("spam", parse("/ban@nostr:$npub\nspam")?.argumentText)
        assertEquals(key, parse("/ban@nostr:$npub, spam")?.executor)
    }

    @Test
    fun otherTextIsNotAnInvocation() {
        for (text in listOf("", "/", "/ ban", " /ban", "ban", "hey /ban", "/etc/hosts", "//comment", "/ban@bob", "/ban@npub1qqq")) {
            assertNull(parse(text), text)
        }
    }

    @Test
    fun aTextTakesTheRestVerbatim() {
        val bound = assertNotNull(parse("/ban   nostr:$npub  two\n  lines ")).bind(ban)
        assertTrue(bound.isValid())
        assertEquals(ArgValue.PubKey(key), bound["target"])
        assertEquals(ArgValue.Text(" two\n  lines "), bound["reason"])
        assertEquals("", bound.rest)
    }

    @Test
    fun missingAndUnreadableArgumentsAreInvalid() {
        assertTrue(parse("/ban $npub")!!.bind(ban).isValid())
        assertFalse(parse("/ban")!!.bind(ban).isValid())
        assertFalse(parse("/ban bob")!!.bind(ban).isValid())

        // An optional argument that is there must be readable too.
        val optional = listOf(ArgTag("n", ArgType.NUMBER, false))
        assertTrue(parse("/roll")!!.bind(optional).isValid())
        assertTrue(parse("/roll 6")!!.bind(optional).isValid())
        assertFalse(parse("/roll six")!!.bind(optional).isValid())
        assertEquals("more", parse("/roll 6 more")!!.bind(optional).rest)
    }

    @Test
    fun entitiesAreReadBareAndPrefixed() {
        val nprofile = NProfile.create(key, listOf(relay))
        val note = NNote.create(key)
        val nevent = NEvent.create(key, null, null, listOf(relay))
        for (prefix in listOf("", "nostr:")) {
            assertEquals(ArgValue.PubKey(key), value(ArgType.PUBKEY, prefix + npub))
            assertEquals(ArgValue.PubKey(key), value(ArgType.PUBKEY, prefix + key))
            assertEquals(ArgValue.PubKey(key, listOf(relay)), value(ArgType.PUBKEY, prefix + nprofile))
            assertEquals(ArgValue.EventId(key), value(ArgType.EVENT, prefix + note))
            assertEquals(ArgValue.EventId(key, listOf(relay)), value(ArgType.EVENT, prefix + nevent))
        }
        assertNull(value(ArgType.PUBKEY, note))
        assertNull(value(ArgType.EVENT, npub))
        assertNull(value(ArgType.PUBKEY, "$npub!"))
        assertNull(value(ArgType.ADDRESS, npub))
    }

    @Test
    fun plainTypes() {
        assertEquals(ArgValue.Relay(relay), value(ArgType.RELAY, "wss://relay.example"))
        assertEquals(ArgValue.Number("007"), value(ArgType.NUMBER, "007"))
        assertNull(value(ArgType.NUMBER, "-7"))
        assertNull(value(ArgType.NUMBER, "1.5"))
        for (yes in listOf("true", "yes", "1", "t", "y")) assertEquals(ArgValue.Bool(true), value(ArgType.BOOL, yes))
        for (no in listOf("false", "no", "0", "f", "n")) assertEquals(ArgValue.Bool(false), value(ArgType.BOOL, no))
        assertNull(value(ArgType.BOOL, "maybe"))
        assertEquals(ArgValue.Choice("on"), value(ArgType.ENUM, "on", "on", "off"))
        assertNull(value(ArgType.ENUM, "up", "on", "off"))
        assertEquals(ArgValue.Word("héllo!"), value(ArgType.WORD, "héllo!"))
    }
}
