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
 * A NIP-5F error: `{"code":5,"message":"user declined"}`. Unknown codes read as [INTERNAL].
 */
data class Nip5fError(
    val code: Int,
    val message: String,
) {
    companion object {
        /** Invalid request: fix it. */
        const val INVALID_REQUEST = 1

        /** Method not supported: don't call it. */
        const val METHOD_NOT_SUPPORTED = 2

        /** Invalid params: fix the call. */
        const val INVALID_PARAMS = 3

        /** Not logged in to that account, or it doesn't exist: log in again before using it. */
        const val NOT_LOGGED_IN = 4

        /** Declined, or nobody answered: keep the login, only this request failed. */
        const val DECLINED = 5

        /** Internal error, or signer locked: report it. */
        const val INTERNAL = 10

        val KNOWN_CODES = setOf(INVALID_REQUEST, METHOD_NOT_SUPPORTED, INVALID_PARAMS, NOT_LOGGED_IN, DECLINED, INTERNAL)

        /** [code] as the spec reads it: unknown codes are [INTERNAL]. */
        fun normalize(code: Int): Int = if (code in KNOWN_CODES) code else INTERNAL

        fun invalidRequest(message: String = "invalid request") = Nip5fError(INVALID_REQUEST, message)

        fun notSupported(method: String) = Nip5fError(METHOD_NOT_SUPPORTED, "method not supported: $method")

        fun invalidParams(message: String) = Nip5fError(INVALID_PARAMS, message)

        fun notLoggedIn(message: String = "not logged in to that account") = Nip5fError(NOT_LOGGED_IN, message)

        fun declined(message: String = "user declined") = Nip5fError(DECLINED, message)

        fun internal(message: String = "internal error") = Nip5fError(INTERNAL, message)
    }
}

/** A NIP-5F request that the signer answered with [error]. */
class Nip5fException(
    val error: Nip5fError,
) : Exception("NIP-5F error ${error.code}: ${error.message}") {
    val code: Int get() = Nip5fError.normalize(error.code)
}
