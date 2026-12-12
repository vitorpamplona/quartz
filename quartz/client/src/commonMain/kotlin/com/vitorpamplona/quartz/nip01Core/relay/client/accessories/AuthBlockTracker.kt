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
package com.vitorpamplona.quartz.nip01Core.relay.client.accessories

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.MachineReadablePrefix
import com.vitorpamplona.quartz.nip01Core.relay.commands.toClient.OkMessage
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.AuthCmd
import com.vitorpamplona.quartz.nip01Core.relay.commands.toRelay.Command
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.utils.InternalQuartzApi
import kotlinx.coroutines.flow.MutableStateFlow

/** [relay]'s `OK false "blocked: …"` to an AUTH event we sent it. */
@InternalQuartzApi
class AuthRefusal(
    val relay: NormalizedRelayUrl,
    val message: String,
)

/**
 * Matches the AUTH events sent to [relays] with those relays' `blocked:` refusals of them: a relay
 * that answers one of our AUTHs `blocked:` refuses the key itself (a ban, a block list), whatever
 * event it publishes. Only `blocked:` counts; any other AUTH refusal (`invalid:` for a stale
 * challenge, `restricted:`) may pass on the next challenge.
 *
 * The two arrive in either order. A relay client writes the socket before `onSent` reaches the
 * listeners, so a fast relay can refuse an AUTH before its id is known here. A refusal of an id
 * not yet seen sent is held, and each side is matched against the other in one atomic update, so
 * neither order loses it. Feed it from a listener's `onSent` and `onIncomingMessage`.
 */
@InternalQuartzApi
class AuthBlockTracker(
    private val relays: Set<NormalizedRelayUrl>,
) {
    private class State(
        val sent: Set<HexKey> = emptySet(),
        val held: Map<HexKey, AuthRefusal> = emptyMap(),
    )

    private val state = MutableStateFlow(State())

    /** Records an AUTH [cmd] sent to [relay]; returns that relay's refusal of it if it came first. */
    fun onSent(
        relay: NormalizedRelayUrl,
        cmd: Command,
    ): AuthRefusal? {
        if (cmd !is AuthCmd || relay !in relays) return null
        val id = cmd.event.id
        while (true) {
            val current = state.value
            val refusal = current.held[id]
            val next = State(current.sent + id, if (refusal == null) current.held else current.held - id)
            if (state.compareAndSet(current, next)) return refusal
        }
    }

    /** Returns the refusal when [msg] is [relay]'s `blocked:` to an AUTH already seen sent; holds it otherwise. */
    fun onOk(
        relay: NormalizedRelayUrl,
        msg: OkMessage,
    ): AuthRefusal? {
        if (msg.success || relay !in relays || MachineReadablePrefix.parse(msg.message) != MachineReadablePrefix.BLOCKED) return null
        val refusal = AuthRefusal(relay, msg.message)
        while (true) {
            val current = state.value
            if (msg.eventId in current.sent) return refusal
            if (state.compareAndSet(current, State(current.sent, current.held + (msg.eventId to refusal)))) return null
        }
    }
}
