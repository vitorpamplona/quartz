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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.nip09Deletions.Nip09DeletionsKindModule
import com.vitorpamplona.quartz.nip42RelayAuth.Nip42RelayAuthKindModule
import com.vitorpamplona.quartz.nip46RemoteSigner.Nip46RemoteSignerKindModule
import com.vitorpamplona.quartz.nip57Zaps.Nip57ZapsKindModule
import com.vitorpamplona.quartz.nip59Giftwrap.Nip59GiftwrapKindModule
import com.vitorpamplona.quartz.nip61Nutzaps.Nip61NutzapsKindModule
import com.vitorpamplona.quartz.nip62RequestToVanish.Nip62RequestToVanishKindModule
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.NipB1Bolt12ZapsKindModule
import com.vitorpamplona.quartz.nipBCOnchainZaps.NipBCOnchainZapsKindModule

/**
 * The kinds Quartz's own engines test events for by class, so they must parse typed for the
 * client, relay, signer and store code to work: what [KindRegistry] installs when the app opts
 * out of [AllKinds] but not of these ([KindAutoInstall.installsMachineryKinds]).
 *
 * - NIP-09 deletions (5) and NIP-62 requests to vanish (62): the stores apply them.
 * - NIP-42 relay auth (22242): the relay client answers challenges, and Kite and the kotlinx
 *   codec read `AUTH` commands into a `RelayAuthEvent`.
 * - NIP-46's `NostrConnectEvent` (24133): the remote signer and its bunker.
 * - NIP-59 seals and gift wraps (13, 1059, 21059): the stores find a wrap's recipient, the relay's inbox
 *   policy reads them, the signers unwrap them.
 * - NIP-57 zaps (9734, 9735, the private zap): the relay's inbox and payment policies, the
 *   signers' private-zap decryption.
 * - NIP-61 nutzaps, NIP-B1 Bolt12 zaps and NIP-BC on-chain zaps: the relay's payment policy.
 *
 * Every one of them is also in [AllKinds]. A module installed twice is installed once.
 */
object MachineryKinds {
    /** The machinery modules, in package order. */
    val modules: List<KindModule> =
        ArrayList<KindModule>(9).apply {
            add(Nip09DeletionsKindModule)
            add(Nip42RelayAuthKindModule)
            add(Nip46RemoteSignerKindModule)
            add(Nip57ZapsKindModule)
            add(Nip59GiftwrapKindModule)
            add(Nip61NutzapsKindModule)
            add(Nip62RequestToVanishKindModule)
            add(NipB1Bolt12ZapsKindModule)
            add(NipBCOnchainZapsKindModule)
        }
}
