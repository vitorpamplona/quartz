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
package com.vitorpamplona.quartz.nip05DnsIdentifiers

/**
 * Resolves the NIP-05 addresses that don't live on DNS, such as Namecoin's `.bit` names
 * (`NamecoinNip05Resolver`, in quartz-namecoin). [Nip05Client] asks it for every address it
 * [handles] instead of fetching the domain's `/.well-known/nostr.json`.
 */
interface Nip05NameResolver {
    /** Whether [nip05] is this resolver's. Decided from the address alone: no I/O. */
    fun handles(nip05: Nip05Id): Boolean

    /** The key and relays [nip05] names, or null when it names none or the lookup failed. */
    suspend fun resolve(nip05: Nip05Id): Nip05KeyInfo?
}
