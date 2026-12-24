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
package com.vitorpamplona.quartz.buzz.huddles

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.huddles` for `KindRegistry`:
 * `HuddleEndedEvent` (48103), `HuddleGuidelinesEvent` (48106), `HuddleLivenessEvent` (48104),
 * `HuddleParticipantJoinedEvent` (48101), `HuddleParticipantLeftEvent` (48102),
 * `HuddleReactionEvent` (24810), `HuddleStartedEvent` (48100).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzHuddlesKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(HuddleEndedEvent.KIND, HuddleGuidelinesEvent.KIND, HuddleLivenessEvent.KIND, HuddleParticipantJoinedEvent.KIND, HuddleParticipantLeftEvent.KIND, HuddleReactionEvent.KIND, HuddleStartedEvent.KIND)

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
            HuddleEndedEvent.KIND -> {
                HuddleEndedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleGuidelinesEvent.KIND -> {
                HuddleGuidelinesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleLivenessEvent.KIND -> {
                HuddleLivenessEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleParticipantJoinedEvent.KIND -> {
                HuddleParticipantJoinedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleParticipantLeftEvent.KIND -> {
                HuddleParticipantLeftEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleReactionEvent.KIND -> {
                HuddleReactionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleStartedEvent.KIND -> {
                HuddleStartedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                HuddleReactionEvent.KIND to KindName("Huddle Reaction", null),
                HuddleStartedEvent.KIND to KindName("Huddle Started", null),
                HuddleParticipantJoinedEvent.KIND to KindName("Huddle Participant Joined", null),
                HuddleParticipantLeftEvent.KIND to KindName("Huddle Participant Left", null),
                HuddleEndedEvent.KIND to KindName("Huddle Ended", null),
                HuddleLivenessEvent.KIND to KindName("Huddle Liveness", null),
                HuddleGuidelinesEvent.KIND to KindName("Huddle Guidelines", null),
            )
}
