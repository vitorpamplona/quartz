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

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.Message
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.CountCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.ReqCmd
import com.vitorpamplona.quartz.nip01Core.relay.server.backend.RequestContext

/**
 * A private relay: only [owner], signed in over NIP-42, writes and reads. Everything is refused
 * until then, gift wraps the owner seals for themselves included (a throwaway key signs those,
 * so the signature can't tell who sent them; the login does).
 *
 * It runs no handshake of its own: stack it after a policy that does and records the login,
 * `VerifyPolicy + OptionalAuthPolicy(relay) + OwnerOnlyPolicy(owner)`. Build it per connection.
 * NIP-77 reconciles answer to the REQ rule, and no subscription opens before the owner signs in,
 * so live events need no screening and keep the engine's zero-decode path.
 */
open class OwnerOnlyPolicy(
    val owner: HexKey,
) : PassThroughPolicy() {
    private var scope: RequestContext? = null

    /** Whether [owner] has signed in on this connection. */
    protected fun ownerSignedIn(): Boolean = scope?.authenticatedUsers?.contains(owner) == true

    override fun onConnect(
        scope: RequestContext,
        send: (Message) -> Unit,
    ) {
        this.scope = scope
    }

    /** Null when the owner is signed in, else the refusal. */
    protected fun ownerRequired(): String? =
        when {
            ownerSignedIn() -> null
            scope?.authenticatedUsers.isNullOrEmpty() -> "auth-required: this relay is private to its owner"
            else -> "restricted: this relay is private to its owner"
        }

    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> = ownerRequired()?.let { PolicyResult.Rejected(it) } ?: PolicyResult.Accepted(cmd)

    override fun accept(cmd: ReqCmd): PolicyResult<ReqCmd> = ownerRequired()?.let { PolicyResult.Rejected(it) } ?: PolicyResult.Accepted(cmd)

    override fun accept(cmd: CountCmd): PolicyResult<CountCmd> = ownerRequired()?.let { PolicyResult.Rejected(it) } ?: PolicyResult.Accepted(cmd)
}
