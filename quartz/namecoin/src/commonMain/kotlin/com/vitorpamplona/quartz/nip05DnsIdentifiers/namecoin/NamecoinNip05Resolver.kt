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
package com.vitorpamplona.quartz.nip05DnsIdentifiers.namecoin

import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Client
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05Id
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05KeyInfo
import com.vitorpamplona.quartz.nip05DnsIdentifiers.Nip05NameResolver

/**
 * NIP-05 over Namecoin: the [Nip05NameResolver] that gives [Nip05Client] the `.bit`, `d/` and
 * `id/` names, read from the chain by a [NamecoinNameResolver] instead of from
 * `/.well-known/nostr.json`.
 *
 * [resolver] runs on each lookup and never in [handles], so an app can build its ElectrumX
 * connections lazily, or swap them when its settings change, and pay nothing until a user
 * meets a `.bit` name:
 *
 * ```kotlin
 * Nip05Client(fetcher, NamecoinNip05Resolver { namecoinServices.resolver })
 * ```
 */
class NamecoinNip05Resolver(
    private val resolver: () -> NamecoinNameResolver,
) : Nip05NameResolver {
    /** Resolves through one [resolver], built already. */
    constructor(resolver: NamecoinNameResolver) : this({ resolver })

    override fun handles(nip05: Nip05Id): Boolean = NamecoinNameResolver.isNamecoinIdentifier(nip05.toValue())

    override suspend fun resolve(nip05: Nip05Id): Nip05KeyInfo? = resolver().resolve(nip05.toValue())?.let { Nip05KeyInfo(it.pubkey, it.relays) }
}
