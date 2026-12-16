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
package com.vitorpamplona.quartz.buzz.relayAdmin

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.SetGrantTag
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A Buzz set-grant admin command (`kind:9034`): an owner or admin appoints ([enabled] true) or
 * revokes a community [grant][com.vitorpamplona.quartz.buzz.relayAdmin.tags.CommunityGrant] for
 * an existing community member [target]. Exactly one `["grant", <name>, "true"|"false"]` tag; no
 * `h` tag (the tenant is the connection host); `content` is empty.
 *
 * The relay decides from the locked roster rows: an owner may change the grants of admins and
 * members, an admin only of members, and nobody an owner's. It records the change in its
 * membership table and republishes the kind:13534 roster, which lists each held grant as
 * `["grant", <pubkey>, <grant>]` ([com.vitorpamplona.quartz.buzz.relayAdmin.buzzRosterGrants]).
 * The command itself is never stored. Ground truth: `buzz-relay/src/handlers/relay_admin.rs`
 * (kind 9034), NOSTR.md "Community maintainers".
 */
@Immutable
class RelayAdminSetGrantEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, KIND, tags, content, sig),
    PubKeyHintProvider {
    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(PTag::parseAsHint)

    override fun linkedPubKeys(): List<HexKey> = listOfNotNull(target())

    /** The member whose grant changes — the single `p` tag. */
    fun target() = tags.relayAdminTarget()

    /** The single well-formed `grant` tag, or null when there is none or more than one. */
    fun grantChange(): SetGrantTag? = tags.relayAdminGrantChange()

    companion object {
        const val KIND = 9034

        fun build(
            target: HexKey,
            grant: String,
            enabled: Boolean,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<RelayAdminSetGrantEvent>.() -> Unit = {},
        ) = eventTemplate<RelayAdminSetGrantEvent>(KIND, "", createdAt) {
            addUnique(PTag.assemble(target, null))
            addUnique(SetGrantTag.assemble(grant, enabled))
            initializer()
        }
    }
}
