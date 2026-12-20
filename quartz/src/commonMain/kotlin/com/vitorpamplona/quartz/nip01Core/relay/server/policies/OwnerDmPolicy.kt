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
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip01Core.store.owner

/**
 * A NIP-17 DM relay for one person: anyone may deliver a gift wrap addressed to [owner], and
 * [owner] may publish anything signed by their key (deletions of received wraps, above all), but
 * only [owner], signed in over NIP-42, reads.
 *
 * Senders are not screened: a wrap hides its sender behind a throwaway key, so the relay can't
 * tell a friend from a spammer. The owner's client unwraps and deletes what it doesn't want with
 * a kind 5 signed by the recipient, which the stores apply to wraps ([owner]).
 *
 * Stack it after a policy that runs the NIP-42 handshake, as [OwnerOnlyPolicy] says.
 */
open class OwnerDmPolicy(
    owner: HexKey,
) : OwnerOnlyPolicy(owner) {
    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> =
        if (cmd.event.owner() == owner) {
            PolicyResult.Accepted(cmd)
        } else {
            PolicyResult.Rejected("restricted: this relay only takes gift wraps addressed to its owner")
        }
}
