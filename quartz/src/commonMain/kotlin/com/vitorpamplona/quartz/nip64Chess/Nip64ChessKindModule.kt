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
package com.vitorpamplona.quartz.nip64Chess

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip64Chess.challenge.accept.LiveChessGameAcceptEvent
import com.vitorpamplona.quartz.nip64Chess.challenge.offer.LiveChessGameChallengeEvent
import com.vitorpamplona.quartz.nip64Chess.draw.LiveChessDrawOfferEvent
import com.vitorpamplona.quartz.nip64Chess.end.LiveChessGameEndEvent
import com.vitorpamplona.quartz.nip64Chess.game.ChessGameEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip64Chess.move.LiveChessMoveEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip64Chess` for `KindRegistry`: `ChessGameEvent`
 * (64), `JesterEvent` (30), `LiveChessGameChallengeEvent` (30064), `LiveChessGameAcceptEvent`
 * (30065), `LiveChessMoveEvent` (30066), `LiveChessGameEndEvent` (30067),
 * `LiveChessDrawOfferEvent` (30068).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip64ChessKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ChessGameEvent.KIND, JesterEvent.KIND, LiveChessGameChallengeEvent.KIND, LiveChessGameAcceptEvent.KIND, LiveChessMoveEvent.KIND, LiveChessGameEndEvent.KIND, LiveChessDrawOfferEvent.KIND)

    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            ChessGameEvent.KIND -> {
                ChessGameEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JesterEvent.KIND -> {
                JesterEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveChessGameChallengeEvent.KIND -> {
                LiveChessGameChallengeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveChessGameAcceptEvent.KIND -> {
                LiveChessGameAcceptEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveChessMoveEvent.KIND -> {
                LiveChessMoveEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveChessGameEndEvent.KIND -> {
                LiveChessGameEndEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveChessDrawOfferEvent.KIND -> {
                LiveChessDrawOfferEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 64 -- a PGN's player/event/site/opening tag pairs are the
                // names a game is found by; its {comments} are the prose. The move
                // text is never indexed (see PgnSearchText).
                is ChessGameEvent -> {
                    event.searchText().let { tiers(event, it.headers, emptyList(), it.comments.joinToString("\n").ifEmpty { null }) }
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                ChessGameEvent.KIND to KindName("Chess Games", "64"),
                JesterEvent.KIND to KindName("Jester Chess", null),
                LiveChessGameChallengeEvent.KIND to KindName("Chess Challenges", "64"),
                LiveChessGameAcceptEvent.KIND to KindName("Chess Game Accept", "64"),
                LiveChessMoveEvent.KIND to KindName("Chess Move", "64"),
                LiveChessGameEndEvent.KIND to KindName("Chess Game End", "64"),
                LiveChessDrawOfferEvent.KIND to KindName("Chess Draw Offer", "64"),
            )
}
