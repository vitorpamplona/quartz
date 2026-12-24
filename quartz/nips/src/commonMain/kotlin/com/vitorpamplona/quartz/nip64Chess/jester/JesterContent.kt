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
package com.vitorpamplona.quartz.nip64Chess.jester

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * JSON content structure for Jester events.
 *
 * Fields marked @EncodeDefault are always serialized even when they match
 * the default value. This is required for jester.nyo.dev compatibility —
 * jester's isStartGameEvent checks arrayEquals(json.history, []) which
 * fails if the field is absent.
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class JesterContent(
    @EncodeDefault val version: String = "0",
    val kind: Int,
    @EncodeDefault val fen: String = JesterProtocol.FEN_START,
    val move: String? = null,
    @EncodeDefault val history: List<String> = emptyList(),
    val nonce: String? = null,
    // Extended fields for Amethyst (backward compatible - jesterui ignores unknown fields)
    val playerColor: String? = null, // "white" or "black" - challenger's color choice
    val result: String? = null, // "1-0", "0-1", "1/2-1/2" for game end
    val termination: String? = null, // "checkmate", "resignation", "draw_agreement", etc.
    // nostr.blue's spelling of the challenger's colour; readers take either, writers write both.
    @SerialName("player_color") val playerColorSnakeCase: String? = null,
    // On a move: its author offers a draw. The other player accepts with a draw-agreement end, or
    // declines by moving. Same name as nostr.blue's.
    @SerialName("draw_offered") val drawOffered: Boolean? = null,
) {
    @Deprecated("Kept for binary compatibility. Removed in 3.0.0.", level = DeprecationLevel.HIDDEN)
    constructor(
        version: String = "0",
        kind: Int,
        fen: String = JesterProtocol.FEN_START,
        move: String? = null,
        history: List<String> = emptyList(),
        nonce: String? = null,
        playerColor: String? = null,
        result: String? = null,
        termination: String? = null,
    ) : this(version, kind, fen, move, history, nonce, playerColor, result, termination, null, null)
}
