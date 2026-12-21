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
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.isTagged
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.EventCmd
import com.vitorpamplona.quartz.nip09Deletions.DeletionRequestEvent
import com.vitorpamplona.quartz.nip57Zaps.ZapReceiptEvent
import com.vitorpamplona.quartz.nip59Giftwrap.wraps.GiftWrapEvent

/**
 * One person's public relay, their outbox and inbox at once (NIP-65): anyone reads; [owner]
 * always writes; others write only events that mention [owner], and only when [isTrusted] says
 * their author is in the owner's web of trust (follows, a NIP-85 rank, …: the app decides).
 *
 * The write rule, first match wins:
 * 1. Signed by [owner]: accepted.
 * 2. A gift wrap: refused. Wraps belong on the owner's DM relay ([OwnerDmPolicy]), where only the
 *    owner reads them; here anyone could.
 * 3. A kind 5 that [acceptDeletion] approves (say, one whose signer has an event stored here, so
 *    someone who left the web of trust can still take back a reply): accepted. Stores only apply
 *    a deletion to its signer's own events, so this can't remove anyone else's.
 * 4. Doesn't tag [owner] in a `p` (or NIP-22's root `P`): refused.
 * 5. A payment to [owner] that [payments] proves (a zap receipt from the owner's Lightning
 *    service, a BOLT12 zap to the owner's offer, a nutzap locked to the owner's key): accepted
 *    whoever paid, since paying is the spam filter. A payment already counted is refused,
 *    `duplicate:`. An on-chain zap needs a chain lookup no policy can wait for: from a trusted
 *    sender it is accepted, from anyone else it goes to [onPending], to be verified and stored
 *    by the caller, and is refused here for now.
 * 6. Its sender [isTrusted]: accepted. A zap receipt's sender is the author of the zap request
 *    inside it, whose signature is checked here; the receipt's own signer is the payee's
 *    Lightning service.
 * 7. Otherwise refused, `restricted:`.
 *
 * It never limits size, rate or storage; stack other policies for that. [isTrusted] runs on every
 * write from someone else, so keep it a lookup.
 */
open class OwnerInboxPolicy(
    val owner: HexKey,
    val isTrusted: (HexKey) -> Boolean,
    val acceptDeletion: (DeletionRequestEvent) -> Boolean = { false },
    val payments: OwnerPayments? = null,
    val onPending: (Event) -> Unit = {},
) : PassThroughPolicy() {
    override fun accept(cmd: EventCmd): PolicyResult<EventCmd> {
        val event = cmd.event
        if (event.pubKey == owner) return PolicyResult.Accepted(cmd)
        if (event is GiftWrapEvent) return PolicyResult.Rejected("restricted: send gift wraps to the owner's DM relay")
        if (event is DeletionRequestEvent && acceptDeletion(event)) return PolicyResult.Accepted(cmd)
        if (!mentionsOwner(event)) return PolicyResult.Rejected("restricted: this relay only takes events that tag its owner")

        val trusted = sender(event)?.let(isTrusted) == true
        when (payments?.check(event)) {
            PaymentVerdict.Paid -> {
                return PolicyResult.Accepted(cmd)
            }

            PaymentVerdict.Duplicate -> {
                return PolicyResult.Rejected("duplicate: this payment is already here")
            }

            PaymentVerdict.Pending -> {
                if (trusted) return PolicyResult.Accepted(cmd)
                onPending(event)
                return PolicyResult.Rejected("restricted: held until its on-chain payment is verified")
            }

            else -> {}
        }
        return if (trusted) PolicyResult.Accepted(cmd) else PolicyResult.Rejected("restricted: not in the owner's web of trust")
    }

    private fun mentionsOwner(event: Event) = event.tags.isTagged("p", owner) || event.tags.isTagged("P", owner)

    /** Who the event is from, for [isTrusted]; null when that can't be told. */
    protected open fun sender(event: Event): HexKey? =
        if (event is ZapReceiptEvent) {
            event.zapRequest?.takeIf { it.verify() }?.pubKey
        } else {
            event.pubKey
        }
}
