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
package com.vitorpamplona.quartz.nip5fSocketSigner.server

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5f
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fClientHello
import com.vitorpamplona.quartz.nip5fSocketSigner.Nip5fPermission

/**
 * Everything a NIP-5F signer decides, left to the app: which accounts it signs for, how it asks
 * the user, and where it keeps logins. [Nip5fSignerServer] does the wire, the validation and
 * the secrets, and calls this.
 *
 * Clients are named by [Nip5fCaller.id], the SHA-256 of the secret this signer gave them, so the
 * app stores logins under it and never needs the secret itself. Everything is `suspend` so an
 * implementation may wait on disk or on the user.
 *
 * The server calls these on the thread that read the request (on IO) or on Default, where
 * requests are signed: signing is CPU work, and measured faster there than on IO. So they must
 * suspend, never block: Default has as many threads as cores (two on some phones), and one blocked
 * on disk or a prompt holds back every other request. Wrap blocking work in
 * `withContext(Dispatchers.IO)` (`Dispatchers.Default` on the web, which has no IO).
 */
interface Nip5fSignerHost {
    /** The `name` this signer greets clients with. */
    val name: String

    /** Whether to offer the optional `nip04_encrypt` / `nip04_decrypt`. */
    val supportsNip04: Boolean get() = true

    /**
     * True when [clientId] is a client this signer gave a secret to and still knows. A client
     * that presents an unknown secret is treated as new and gets another one on its next login.
     */
    suspend fun isKnownClient(clientId: String): Boolean

    /**
     * `get_public_key`, the login: ask the user to pick an account to give [client], even if it
     * already has some, and decide on the [Nip5fLoginRequest.permissions] it asked for. Record the
     * login under [Nip5fCaller.id] and return the account, or [Nip5fLoginDecision.Declined].
     */
    suspend fun login(request: Nip5fLoginRequest): Nip5fLoginDecision

    /** True when [clientId] is logged in to [pubKey]. Must not ask the user. */
    suspend fun isLoggedIn(
        clientId: String,
        pubKey: HexKey,
    ): Boolean

    /** Logs [clientId] out of [pubKey] and forgets what that login could do without asking. */
    suspend fun logout(
        clientId: String,
        pubKey: HexKey,
    )

    /**
     * May [client] do [operation] as [pubKey], which it is logged in to? Asks the user unless a
     * standing permission answers. False is a decline (error `5`), so the login stays.
     */
    suspend fun authorize(
        client: Nip5fCaller,
        pubKey: HexKey,
        operation: Nip5fOperation,
    ): Boolean

    /**
     * The signer for [pubKey], or null while it is locked or gone (error `10`). Asked before
     * [authorize], so a locked account answers `10` without a prompt; a host that keeps logins
     * while an account is unavailable says so here, not by answering false from [isLoggedIn].
     */
    suspend fun signerFor(pubKey: HexKey): NostrSigner?
}

/**
 * The client on one connection. [id] is stable across connections for a client that keeps its
 * secret; [hello] holds its display hints, which MUST NOT be used for decisions.
 */
data class Nip5fCaller(
    val id: String,
    val hello: Nip5fClientHello,
    /** True when this client presented no valid secret on this connection and is new to the signer. */
    val isNew: Boolean,
)

/** A `get_public_key`. */
data class Nip5fLoginRequest(
    val client: Nip5fCaller,
    val permissions: List<Nip5fPermission>,
)

sealed class Nip5fLoginDecision {
    /** The user gave the client [pubKey]. */
    data class Approved(
        val pubKey: HexKey,
    ) : Nip5fLoginDecision()

    /** The user said no, or nobody answered. */
    data class Declined(
        val reason: String = "user declined",
    ) : Nip5fLoginDecision()
}

/** What a logged-in client asks to do. */
sealed class Nip5fOperation {
    abstract val method: String

    data class SignEvent(
        val template: EventTemplate<Event>,
    ) : Nip5fOperation() {
        override val method get() = Nip5f.METHOD_SIGN_EVENT
    }

    data class Encrypt(
        override val method: String,
        val peer: HexKey,
        val plaintext: String,
    ) : Nip5fOperation()

    data class Decrypt(
        override val method: String,
        val peer: HexKey,
        val ciphertext: String,
    ) : Nip5fOperation()
}
