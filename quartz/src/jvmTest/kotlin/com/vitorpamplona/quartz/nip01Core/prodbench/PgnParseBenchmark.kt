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
package com.vitorpamplona.quartz.nip01Core.prodbench

import com.vitorpamplona.quartz.nip64Chess.PGNParser
import kotlin.test.Test

/**
 * `PGNParser.parse` on a 40-move game with comments, a variation and NAGs: µs per game.
 *
 * Opt-in: `./gradlew :quartz:jvmTest --tests "*.PgnParseBenchmark" -PgcBench=1 -i`
 */
class PgnParseBenchmark {
    private val enabled = System.getProperty("gcBench") != null

    private val game =
        buildString {
            appendLine("[Event \"Casual Game\"]")
            appendLine("[Site \"Nostr\"]")
            appendLine("[White \"Alice\"]")
            appendLine("[Black \"Bob\"]")
            appendLine("[Result \"1-0\"]")
            appendLine()
            val moves =
                listOf(
                    "e4 e5",
                    "Nf3 Nc6",
                    "Bb5 a6",
                    "Ba4 Nf6",
                    "O-O Be7",
                    "Re1 b5",
                    "Bb3 d6",
                    "c3 O-O",
                    "h3 Nb8",
                    "d4 Nbd7",
                    "c4 c6",
                    "cxb5 axb5",
                    "Nc3 Bb7",
                    "Bg5 b4",
                    "Nb1 h6",
                    "Bh4 c5",
                    "dxe5 Nxe4",
                    "Bxe7 Qxe7",
                    "exd6 Qf6",
                    "Nbd2 Nxd6",
                    "Nc4 Nxc4",
                    "Bxc4 Nb6",
                    "Ne5 Rae8",
                    "Bxf7+ Rxf7",
                    "Nxf7 Rxe1+",
                    "Qxe1 Kxf7",
                    "Qe3 Qg5",
                    "Qxg5 hxg5",
                    "b3 Ke6",
                    "a3 Kd6",
                    "axb4 cxb4",
                    "Ra5 Nd5",
                    "f3 Bc8",
                    "Kf2 Bf5",
                    "Ra7 g6",
                    "Ra6+ Kc5",
                    "Ke1 Nf4",
                    "g3 Nxh3",
                    "Kd2 Kb5",
                    "Rd6 Kc5",
                )
            moves.forEachIndexed { i, m ->
                append("${i + 1}. $m ")
                if (i == 3) append("{a comment} ")
                if (i == 7) append("(8. d4 d5) ")
                if (i == 11) append("\$1 ")
            }
            append("1-0")
        }

    @Test
    fun pgnParse() {
        if (!enabled) return
        var sink = 0
        repeat(2_000) {
            sink +=
                PGNParser
                    .parse(game)
                    .getOrThrow()
                    .moves.size
        }
        var best = Long.MAX_VALUE
        repeat(15) {
            val t0 = System.nanoTime()
            repeat(200) {
                sink +=
                    PGNParser
                        .parse(game)
                        .getOrThrow()
                        .moves.size
            }
            best = minOf(best, System.nanoTime() - t0)
        }
        println(
            "=== PGNParser.parse, 80-ply game: %.1f us/game (moves=%d) ===".format(
                best / 200.0 / 1000.0,
                PGNParser
                    .parse(game)
                    .getOrThrow()
                    .moves.size,
            ),
        )
        if (sink == -1) println(sink)
    }
}
