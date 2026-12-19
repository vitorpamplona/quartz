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
package com.vitorpamplona.quartz.buzz.workflow

import com.vitorpamplona.crypto.sha2.sha256
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.toHexKey

/**
 * A Buzz workflow approval token: the UUID the relay issues for one paused approval step. A grant
 * or a denial (kind 46030/46031) never carries the token itself: its `d` tag is the lowercase hex
 * SHA-256 of the token's UTF-8 bytes, which the relay looks up (`handle_approval_grant` in
 * `buzz-relay/src/handlers/command_executor.rs`; `cmd_approve_step` in `buzz-cli`). A run id, or
 * any other value, is answered `invalid: approval not found`.
 *
 * Buzz at `5414efb66` does not issue tokens yet: a run that reaches a `request_approval` step
 * fails with `approval_not_supported` (`buzz-workflow` `finalize_run`, WF-08).
 */
object BuzzApprovalToken {
    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** Whether [token] has the shape of a relay-issued token (a UUID). */
    fun isToken(token: String): Boolean = UUID.matches(token)

    /** The `d` tag value a grant or denial of [token] carries. */
    fun hash(token: String): HexKey = sha256(token.encodeToByteArray()).toHexKey()
}
