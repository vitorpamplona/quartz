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

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement

/** Any line on a NIP-5F socket, parsed by [Nip5fJson]. */
sealed interface Nip5fMessage

/** The first line a signer sends on every connection. */
data class Nip5fSignerHello(
    val name: String,
    val supportedMethods: List<String>,
) : Nip5fMessage

/**
 * What a client says about itself before its first request, all optional. [client], [url] and
 * [image] are display hints only and MUST NOT be used for decisions; [secret] is the one a signer
 * gave this client before.
 */
data class Nip5fClientHello(
    val client: String? = null,
    val url: String? = null,
    val image: String? = null,
    val secret: String? = null,
) : Nip5fMessage

/** `{"id","method","params"}`. [params] stays a JSON tree: each method reads its own. */
data class Nip5fRequest(
    val id: String,
    val method: String,
    val params: JsonArray,
) : Nip5fMessage

/**
 * `{"id","result","error"}`, plus the `secret` a signer may hand a client beside a result.
 * [id] is null for errors that can't be matched to a request.
 */
data class Nip5fResponse(
    val id: String?,
    val result: JsonElement?,
    val error: Nip5fError?,
    val secret: String? = null,
) : Nip5fMessage

/** A line that is not a NIP-5F message. [id] is set when it had one, so it can be answered. */
data class Nip5fInvalidMessage(
    val id: String?,
    val reason: String,
) : Nip5fMessage
