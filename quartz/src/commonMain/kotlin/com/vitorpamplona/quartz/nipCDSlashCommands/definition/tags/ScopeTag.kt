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
package com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer
import com.vitorpamplona.quartz.utils.Hex
import com.vitorpamplona.quartz.utils.ensure

/** `["s", "<scope>"]`: what events trigger the command. See [com.vitorpamplona.quartz.nipCDSlashCommands.definition.inScope]. */
@Immutable
sealed interface ScopeTag {
    /** The text of the tag's value. */
    fun toScope(): String

    fun toTagArray(): Array<String> = arrayOf(TAG_NAME, toScope())

    /** `kind:9`: the invocation is an event of this kind. */
    data class OfKind(
        val kind: Int,
    ) : ScopeTag {
        override fun toScope() = "$KIND_PREFIX$kind"
    }

    /** `relay:wss://relay.example`: the executor listens on this relay. */
    data class OnRelay(
        val relay: NormalizedRelayUrl,
    ) : ScopeTag {
        override fun toScope() = RELAY_PREFIX + relay.url
    }

    /** `author:<pubkey>`: the invocation is by this person. */
    data class ByAuthor(
        val pubKey: HexKey,
    ) : ScopeTag {
        override fun toScope() = AUTHOR_PREFIX + pubKey
    }

    /** `tag:h` or `tag:h:62af9b0`: the invocation carries a non-empty tag of this name, or one with this value. */
    data class WithTag(
        val name: String,
        val value: String? = null,
    ) : ScopeTag {
        override fun toScope() = if (value == null) TAG_PREFIX + name else "$TAG_PREFIX$name:$value"
    }

    /** A scope this version can't read. It limits the command in some way, so nothing is known to be in it. */
    data class Unknown(
        val scope: String,
    ) : ScopeTag {
        override fun toScope() = scope
    }

    companion object {
        const val TAG_NAME = "s"
        private const val KIND_PREFIX = "kind:"
        private const val RELAY_PREFIX = "relay:"
        private const val AUTHOR_PREFIX = "author:"
        private const val TAG_PREFIX = "tag:"

        fun parse(tag: Array<String>): ScopeTag? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            ensure(tag[1].isNotEmpty()) { return null }
            return parse(tag[1])
        }

        fun parse(scope: String): ScopeTag =
            when {
                scope.startsWith(KIND_PREFIX) -> scope.removePrefix(KIND_PREFIX).toIntOrNull()?.let(::OfKind)
                scope.startsWith(RELAY_PREFIX) -> RelayUrlNormalizer.normalizeOrNull(scope.removePrefix(RELAY_PREFIX))?.let(::OnRelay)
                scope.startsWith(AUTHOR_PREFIX) -> scope.removePrefix(AUTHOR_PREFIX).takeIf { Hex.isHex64(it) }?.let { ByAuthor(it.lowercase()) }
                scope.startsWith(TAG_PREFIX) -> parseTag(scope.removePrefix(TAG_PREFIX))
                else -> null
            } ?: Unknown(scope)

        private fun parseTag(rest: String): WithTag? {
            val name = rest.substringBefore(':')
            ensure(name.isNotEmpty()) { return null }
            // A value may hold colons of its own (an address, a url).
            return WithTag(name, if (name.length == rest.length) null else rest.substring(name.length + 1))
        }
    }
}
