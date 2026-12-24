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
package com.vitorpamplona.quartz.nipB7Blossom.server

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.OptimizedJsonMapper
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.utils.TimeUtils
import kotlin.io.encoding.Base64

/**
 * Server side of [BlossomAuthorizationEvent]: checks a BUD-11 `Authorization: Nostr <base64>`
 * header for one request, in the spec's order:
 *
 *  1. a kind-24242 event,
 *  2. `created_at` in the past (up to [toleranceSeconds] of clock skew),
 *  3. an `expiration` tag in the future,
 *  4. a `t` tag naming the endpoint's verb,
 *  5. when the token carries `server` tags, one of them is one of [serverDomains],
 *  6. when the endpoint names a blob, an `x` tag with its hash,
 *
 * and the signature last, since it is the only costly check. Tokens are reusable until they
 * expire, as BUD-11 says, so nothing is remembered between calls.
 *
 * The header may be base64url without padding (BUD-11) or plain base64 with it (what most clients,
 * Amethyst's [BlossomAuthorizationEvent.toAuthorizationHeader] included, send).
 *
 * [Result.Missing] and [Result.Malformed] are a 401. Whether a [Result.Verified] pubkey may do the
 * thing (a 403 if not) is the server's policy, not this class's.
 */
class BlossomAuthVerifier(
    /**
     * Every bare domain this server answers at (its IP address and a domain pointed at it, say),
     * asked on each call so one added later counts from the next request: a client signs the
     * address it uploads to. Matched against `server` tags; empty skips the check.
     */
    private val serverDomains: () -> Collection<String>,
    private val now: () -> Long = { TimeUtils.now() },
    private val toleranceSeconds: Long = 60,
) {
    /** A server that answers at one domain; null skips the check. */
    constructor(
        serverDomain: String?,
        now: () -> Long = { TimeUtils.now() },
        toleranceSeconds: Long = 60,
    ) : this(fixed(listOfNotNull(serverDomain)), now, toleranceSeconds)

    /**
     * Checks [authorizationHeader] for an endpoint of [verb] (`get`, `upload`, `list`, `delete`,
     * `media`). [hash] is the blob the request is about, or null for an endpoint that names none
     * (`list`, a legacy `PUT /upload` before its body is read).
     */
    fun verify(
        authorizationHeader: String?,
        verb: String,
        hash: HexKey?,
    ): Result {
        if (authorizationHeader.isNullOrBlank()) return Result.Missing
        if (!authorizationHeader.startsWith(BlossomAuthorizationEvent.AUTH_HEADER_SCHEME)) {
            return Result.Malformed("expected 'Nostr <base64>' authorization")
        }
        val json =
            decodeToken(authorizationHeader.substring(BlossomAuthorizationEvent.AUTH_HEADER_SCHEME.length).trim())
                ?: return Result.Malformed("authorization is not base64")
        val event =
            try {
                OptimizedJsonMapper.fromJson(json)
            } catch (_: Exception) {
                return Result.Malformed("authorization is not a Nostr event")
            }
        if (event.kind != BlossomAuthorizationEvent.KIND) return Result.Malformed("authorization is kind ${event.kind}, not 24242")

        val auth = BlossomAuthorizationEvent(event.id, event.pubKey, event.createdAt, event.tags, event.content, event.sig)
        val nowSec = now()
        if (auth.createdAt > nowSec + toleranceSeconds) return Result.Malformed("authorization is from the future")
        val expiration = auth.expiration() ?: return Result.Malformed("authorization has no expiration")
        if (expiration <= nowSec) return Result.Malformed("authorization expired")
        if (auth.type() != verb) return Result.Malformed("authorization is for '${auth.type()}', not '$verb'")
        val domains = serverDomains()
        if (domains.isNotEmpty()) {
            val servers = auth.servers()
            if (servers.isNotEmpty() && servers.none { server -> domains.any { it.equals(server, ignoreCase = true) } }) {
                return Result.Malformed("authorization is for another server")
            }
        }
        if (hash != null && auth.hashes().none { it.equals(hash, ignoreCase = true) }) {
            return Result.Malformed("authorization does not name this blob")
        }
        if (!event.verify()) return Result.Malformed("bad signature")
        return Result.Verified(auth.pubKey, auth)
    }

    private fun decodeToken(token: String): String? {
        // base64url and plain base64 differ in two characters; padding is optional in both.
        val standard = token.replace('-', '+').replace('_', '/').trimEnd('=')
        return try {
            LENIENT.decode(standard).decodeToString()
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    sealed interface Result {
        data class Verified(
            val pubkey: HexKey,
            val event: BlossomAuthorizationEvent,
        ) : Result

        data object Missing : Result

        data class Malformed(
            val reason: String,
        ) : Result
    }

    companion object {
        const val VERB_GET = "get"
        const val VERB_UPLOAD = "upload"
        const val VERB_LIST = "list"
        const val VERB_DELETE = "delete"

        private val LENIENT = Base64.Default.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL)
    }
}

private fun fixed(domains: Collection<String>): () -> Collection<String> = { domains }
