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
package com.vitorpamplona.quartz.nip5fSocketSigner

/**
 * NIP-5F: Unix Socket Signer. Programs on a computer ask a local signer to sign and encrypt over
 * a Unix domain socket, one JSON object per line.
 *
 * - [com.vitorpamplona.quartz.nip5fSocketSigner.client.NostrSignerSocket] is a [com.vitorpamplona.quartz.nip01Core.signers.NostrSigner]
 *   that logs in to such a signer and sends it every request.
 * - [com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerServer] is the signer side: it
 *   validates the wire and hands every decision (which account, ask the user or not, the secrets)
 *   to the app's [com.vitorpamplona.quartz.nip5fSocketSigner.server.Nip5fSignerHost].
 * - The socket itself is a [com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fConnector] /
 *   [com.vitorpamplona.quartz.nip5fSocketSigner.transport.Nip5fListener]; the JVM ones are
 *   `UnixSocketConnector` and `UnixSocketListener`.
 */
object Nip5f {
    /** The env var that overrides [DEFAULT_SOCKET_RELATIVE_PATH]. */
    const val SOCKET_ENV_VAR = "NOSTR_SIGNER_SOCKET"

    /** Where the socket is, under `$HOME` (the profile folder on Windows). */
    const val DEFAULT_SOCKET_RELATIVE_PATH = ".local/share/nostr/signer.sock"

    /** The longest line either side may send, in UTF-8 bytes. */
    const val MAX_LINE_BYTES = 1024 * 1024

    const val METHOD_GET_PUBLIC_KEY = "get_public_key"
    const val METHOD_PING = "ping"
    const val METHOD_DISCONNECT = "disconnect"
    const val METHOD_SIGN_EVENT = "sign_event"
    const val METHOD_NIP44_ENCRYPT = "nip44_encrypt"
    const val METHOD_NIP44_DECRYPT = "nip44_decrypt"
    const val METHOD_NIP04_ENCRYPT = "nip04_encrypt"
    const val METHOD_NIP04_DECRYPT = "nip04_decrypt"

    /** What every signer MUST support. */
    val REQUIRED_METHODS =
        listOf(
            METHOD_GET_PUBLIC_KEY,
            METHOD_SIGN_EVENT,
            METHOD_NIP44_ENCRYPT,
            METHOD_NIP44_DECRYPT,
            METHOD_PING,
            METHOD_DISCONNECT,
        )

    /** The optional NIP-04 methods. */
    val NIP04_METHODS = listOf(METHOD_NIP04_ENCRYPT, METHOD_NIP04_DECRYPT)

    /** Minimum randomness of a client secret, in bytes (128 bits). */
    const val SECRET_BYTES = 16

    /**
     * The socket path for a user whose home folder is [home], honouring `$NOSTR_SIGNER_SOCKET`
     * as read by [env]. Clients SHOULD use the env var when set; a signer that serves somewhere else
     * is only reachable by clients started with it.
     */
    fun socketPath(
        home: String,
        env: (String) -> String? = { null },
    ): String {
        env(SOCKET_ENV_VAR)?.takeIf { it.isNotBlank() }?.let { return it }
        val sep = if (home.contains('\\') && !home.contains('/')) '\\' else '/'
        val base = home.trimEnd('/', '\\')
        return base + sep + DEFAULT_SOCKET_RELATIVE_PATH.replace('/', sep)
    }

    /** NIP-5F's only pubkey form: 64 lowercase hex characters. */
    fun isPubKey(value: String?): Boolean {
        if (value == null || value.length != 64) return false
        for (c in value) {
            if (c !in '0'..'9' && c !in 'a'..'f') return false
        }
        return true
    }
}
