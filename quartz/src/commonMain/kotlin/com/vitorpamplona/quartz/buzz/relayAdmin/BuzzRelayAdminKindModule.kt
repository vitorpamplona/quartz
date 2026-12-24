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

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.relayAdmin` for `KindRegistry`:
 * `RelayAdminAddMemberEvent` (9030), `RelayAdminChangeRoleEvent` (9032),
 * `RelayAdminRemoveMemberEvent` (9031), `RelayAdminSetGrantEvent` (9034).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzRelayAdminKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(RelayAdminAddMemberEvent.KIND, RelayAdminChangeRoleEvent.KIND, RelayAdminRemoveMemberEvent.KIND, RelayAdminSetGrantEvent.KIND)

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
            RelayAdminAddMemberEvent.KIND -> {
                RelayAdminAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminChangeRoleEvent.KIND -> {
                RelayAdminChangeRoleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminRemoveMemberEvent.KIND -> {
                RelayAdminRemoveMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminSetGrantEvent.KIND -> {
                RelayAdminSetGrantEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                RelayAdminAddMemberEvent.KIND to KindName("Relay Admin Add Member", null),
                RelayAdminRemoveMemberEvent.KIND to KindName("Relay Admin Remove Member", null),
                RelayAdminChangeRoleEvent.KIND to KindName("Relay Admin Change Role", null),
                RelayAdminSetGrantEvent.KIND to KindName("Relay Admin Set Grant", null),
            )
}
