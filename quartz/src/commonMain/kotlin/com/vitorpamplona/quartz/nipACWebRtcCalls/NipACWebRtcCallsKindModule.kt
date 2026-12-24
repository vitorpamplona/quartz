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
package com.vitorpamplona.quartz.nipACWebRtcCalls

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallAnswerEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallHangupEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallIceCandidateEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallOfferEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallRejectEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallRenegotiateEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nipACWebRtcCalls` for `KindRegistry`:
 * `CallAnswerEvent` (25051), `CallHangupEvent` (25053), `CallIceCandidateEvent` (25052),
 * `CallOfferEvent` (25050), `CallRejectEvent` (25054), `CallRenegotiateEvent` (25055).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object NipACWebRtcCallsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(CallAnswerEvent.KIND, CallHangupEvent.KIND, CallIceCandidateEvent.KIND, CallOfferEvent.KIND, CallRejectEvent.KIND, CallRenegotiateEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            CallAnswerEvent.KIND -> {
                CallAnswerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallHangupEvent.KIND -> {
                CallHangupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallIceCandidateEvent.KIND -> {
                CallIceCandidateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallOfferEvent.KIND -> {
                CallOfferEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallRejectEvent.KIND -> {
                CallRejectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallRenegotiateEvent.KIND -> {
                CallRenegotiateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                CallOfferEvent.KIND to KindName("Call Offer", "AC"),
                CallAnswerEvent.KIND to KindName("Call Answer", "AC"),
                CallIceCandidateEvent.KIND to KindName("Call ICE Candidate", "AC"),
                CallHangupEvent.KIND to KindName("Call Hangup", "AC"),
                CallRejectEvent.KIND to KindName("Call Reject", "AC"),
                CallRenegotiateEvent.KIND to KindName("Call Renegotiate", "AC"),
            )
}
