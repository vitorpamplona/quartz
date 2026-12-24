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
package com.vitorpamplona.quartz.nipCDSlashCommands.definition

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.BaseAddressableEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip50Search.IndexableFieldVisitor
import com.vitorpamplona.quartz.nip50Search.SearchableEvent
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ArgType
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.CommandTag
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag
import com.vitorpamplona.quartz.nipCDSlashCommands.invocation.SlashCommandInvocation
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * NIP-CD slash command definition: the interface of a service (its author, the executor), invoked
 * as plain text at the start of any event's content. See [SlashCommandInvocation].
 */
@Immutable
class SlashCommandEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : BaseAddressableEvent(id, pubKey, createdAt, KIND, tags, content, sig),
    SearchableEvent {
    override fun indexableContent() = listOfNotNull(title(), command(), description()).joinToString("\n")

    override fun forEachIndexableField(visitor: IndexableFieldVisitor) {
        if (!visitor.visit(title())) return
        if (!visitor.visit(command())) return
        visitor.visit(description())
    }

    /** The trigger, without its slash. Null on a malformed definition, which can't be invoked. */
    fun command() = tags.command()

    fun title() = tags.commandTitle()

    /** Usage, including any reply or context conventions. */
    fun description() = tags.commandDescription()

    /** The arguments, in the order they are written. */
    fun args() = tags.commandArgs()

    /** What events trigger it; none means any. */
    fun scopes() = tags.commandScopes()

    /** Whether an event like this is in the command's scope; see [inScope] for [relays]. */
    fun isInScope(
        kind: Int,
        author: HexKey,
        tags: TagArray,
        relays: Set<NormalizedRelayUrl>? = null,
    ) = scopes().inScope(kind, author, tags, relays)

    /** Whether [invocation] names this command: its trigger, and this author when it targets one. */
    fun isNamedBy(invocation: SlashCommandInvocation) = invocation.command == command() && (invocation.executor == null || invocation.executor == pubKey)

    /** Whether [event] invokes this command: it starts with an invocation naming it and is in its scope. */
    fun isInvokedBy(
        event: Event,
        relays: Set<NormalizedRelayUrl>? = null,
    ): Boolean {
        val invocation = SlashCommandInvocation.parse(event.content) ?: return false
        return isNamedBy(invocation) && isInScope(event.kind, event.pubKey, event.tags, relays)
    }

    companion object {
        const val KIND = 31992

        fun createAddress(
            pubKey: HexKey,
            dTag: String,
        ) = Address(KIND, pubKey, dTag)

        /**
         * A definition. Arguments are positional, so optional and text ones come after the required
         * ones, and there is at most one of either: only the last of [args] may be one.
         */
        @OptIn(ExperimentalUuidApi::class)
        fun build(
            command: String,
            title: String,
            description: String,
            args: List<ArgTag> = emptyList(),
            scopes: List<ScopeTag> = emptyList(),
            dTag: String = Uuid.random().toString(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<SlashCommandEvent>.() -> Unit = {},
        ) = eventTemplate(KIND, "", createdAt) {
            require(CommandTag.isValid(command)) { "A command is one word, without its slash: $command" }
            require(args.dropLast(1).all { it.required && it.type != ArgType.TEXT }) { "Only the last argument may be optional or a text" }

            dTag(dTag)
            command(command)
            title(title)
            description(description)
            args(args)
            scopes(scopes)

            initializer()
        }
    }
}
