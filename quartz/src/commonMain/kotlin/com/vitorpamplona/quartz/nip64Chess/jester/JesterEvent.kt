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

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.JsonMapper
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastMapNotNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.PubKeyHintProvider
import com.vitorpamplona.quartz.nip01Core.hints.types.EventIdHint
import com.vitorpamplona.quartz.nip01Core.hints.types.PubKeyHint
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.people.taggedUserIds
import com.vitorpamplona.quartz.nip64Chess.Color
import com.vitorpamplona.quartz.nip64Chess.GameResult
import com.vitorpamplona.quartz.nip64Chess.GameTermination
import com.vitorpamplona.quartz.utils.TimeUtils
import com.vitorpamplona.quartz.utils.cache.CachedNull
import kotlin.concurrent.Volatile

/**
 * Jester Chess Event (Kind 30)
 *
 * Unified event class for all Jester chess messages.
 * The content.kind field determines the event type:
 * - 0: Game start/challenge
 * - 1: Move
 * - 2: Chat
 */
@Immutable
class JesterEvent(
    id: HexKey,
    pubKey: HexKey,
    createdAt: Long,
    tags: Array<Array<String>>,
    content: String,
    sig: HexKey,
) : Event(id, pubKey, createdAt, JesterProtocol.KIND, tags, content, sig),
    EventHintProvider,
    PubKeyHintProvider {
    // A move's `e` tags are its game's start event and the move it follows. A start event's are
    // discovery references (START_POSITION_HASH, or a direct challenge's private ref): digests,
    // not events to fetch, so a start event hints and links no event.
    override fun eventHints(): List<EventIdHint> = if (isStartEvent()) emptyList() else tags.mapNotNull { tag -> ETag.parseAsHint(tag)?.takeIf { it.eventId != JesterProtocol.START_POSITION_HASH } }

    /** `ROOT`: the game's start event; `PARENT`: the move this one follows (`e`). */
    override fun linkedEventIds(): List<HexKey> = gameEventIds()

    override fun pubKeyHints(): List<PubKeyHint> = tags.fastMapNotNull(PTag::parseAsHint)

    /** `OPPONENT`: the other player of a private game (`p`). */
    override fun linkedPubKeys(): List<HexKey> = opponentKeys()

    /** A move's `e` ids, in tag order: the start event, then the move it follows. Empty for a start event, whose `e` tags are references, not events. */
    fun gameEventIds(): List<HexKey> = if (isStartEvent()) emptyList() else tags.mapNotNull { tag -> ETag.parseId(tag)?.takeIf { it != JesterProtocol.START_POSITION_HASH } }

    /** A direct challenge's private references (see [JesterProtocol.privateStartRef]); empty for an open one or a move. */
    fun privateStartRefs(): List<HexKey> = if (isStartEvent()) tags.gameEventRefs().filter { it != JesterProtocol.START_POSITION_HASH } else emptyList()

    /**
     * True when [pubkey] may take this challenge's empty seat: anyone on an open challenge, only
     * the named player on a direct one (by its private reference, or by its `p` when it has none).
     */
    fun isSeatOpenTo(pubkey: HexKey): Boolean {
        if (pubkey == this.pubKey) return false
        val refs = privateStartRefs()
        if (refs.isNotEmpty()) return JesterProtocol.privateStartRef(pubkey) in refs
        val named = opponentKeys()
        return named.isEmpty() || pubkey in named
    }

    /** Every 64-char `p` key, in tag order. Jester writes one; [opponentPubkey] reads the first `p` unvalidated. */
    fun opponentKeys(): List<HexKey> = tags.taggedUserIds()

    @kotlinx.serialization.Transient
    @kotlin.jvm.Transient
    @Volatile
    private var parsedContentCache: Any? = null // JesterContent, or CachedNull

    private val parsedContent: JesterContent?
        get() {
            val cached = parsedContentCache
            if (cached != null) return cached as? JesterContent
            val parsed =
                try {
                    JsonMapper.fromJson<JesterContent>(content)
                } catch (e: Exception) {
                    null
                }
            parsedContentCache = parsed ?: CachedNull
            return parsed
        }

    /** Get the content kind (0=start, 1=move, 2=chat) */
    fun contentKind(): Int? = parsedContent?.kind

    /** Check if this is a game start event */
    fun isStartEvent(): Boolean = parsedContent?.kind == JesterProtocol.CONTENT_KIND_START

    /** Check if this is a move event */
    fun isMoveEvent(): Boolean = parsedContent?.kind == JesterProtocol.CONTENT_KIND_MOVE

    /** Get the FEN position */
    fun fen(): String? = parsedContent?.fen

    /** Get the latest move (SAN notation) */
    fun move(): String? = parsedContent?.move

    /** Get the full move history */
    fun history(): List<String> = parsedContent?.history ?: emptyList()

    /** Get the nonce (for start events) */
    fun nonce(): String? = parsedContent?.nonce

    /** The challenger's colour, from `playerColor` or nostr.blue's `player_color`; null when it says neither. */
    fun playerColor(): Color? =
        (parsedContent?.playerColor ?: parsedContent?.playerColorSnakeCase)?.let {
            if (it == "white") Color.WHITE else Color.BLACK
        }

    /** True when this move offers its opponent a draw (`draw_offered`). */
    fun drawOffered(): Boolean = parsedContent?.drawOffered == true

    /** Get the game result (for end events) */
    fun result(): String? = parsedContent?.result

    /** Get the termination reason (for end events) */
    fun termination(): String? = parsedContent?.termination

    /** Get the start event ID (first e-tag) */
    fun startEventId(): String? = tags.firstGameEventRef()

    /** Get the head/parent move ID (second e-tag, for moves) */
    fun headEventId(): String? = tags.gameEventRefs().getOrNull(1)

    /** Get opponent pubkey (p-tag, for private games) */
    fun opponentPubkey(): String? = tags.jesterOpponent()

    /** Get all e-tags */
    fun eTags(): List<String> = tags.gameEventRefs()

    companion object {
        const val KIND = JesterProtocol.KIND

        /**
         * Build a game start event (open challenge)
         *
         * @param playerColor Color the challenger wants to play
         * @param nonce Unique nonce for this game
         * @param createdAt Event timestamp
         */
        fun buildStart(
            playerColor: Color,
            nonce: String = generateNonce(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> {
            val content =
                JesterContent(
                    kind = JesterProtocol.CONTENT_KIND_START,
                    fen = JesterProtocol.FEN_START,
                    history = emptyList(),
                    nonce = nonce,
                    playerColor = colorName(playerColor),
                    playerColorSnakeCase = colorName(playerColor),
                )
            return eventTemplate(KIND, JsonMapper.toJson(content), createdAt) {
                // Reference the standard start position for game discovery
                gameEventRef(JesterProtocol.START_POSITION_HASH)
                initializer()
            }
        }

        /**
         * A game start the way jesterui writes one: an open challenge ([opponentPubkey] null)
         * refers to the start position, so every lobby finds it; a direct one refers only to its
         * opponent's [JesterProtocol.privateStartRef], which keeps it out of the lobby, and also
         * tags them so clients that read `#p` notify them. jesterui seats the creator as white
         * whatever [playerColor] says; Amethyst and nostr.blue read it.
         */
        fun buildChallenge(
            playerColor: Color,
            opponentPubkey: HexKey?,
            nonce: String = generateNonce(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> {
            if (opponentPubkey == null) return buildStart(playerColor, nonce, createdAt, initializer)
            val content =
                JesterContent(
                    kind = JesterProtocol.CONTENT_KIND_START,
                    fen = JesterProtocol.FEN_START,
                    history = emptyList(),
                    nonce = nonce,
                    playerColor = colorName(playerColor),
                    playerColorSnakeCase = colorName(playerColor),
                )
            return eventTemplate(KIND, JsonMapper.toJson(content), createdAt) {
                gameEventRef(JesterProtocol.privateStartRef(opponentPubkey))
                jesterOpponent(opponentPubkey)
                initializer()
            }
        }

        /**
         * Build a private game start event (direct challenge). It now writes jesterui's private
         * reference instead of START_POSITION_HASH, so the game no longer shows in public lobbies.
         */
        @Deprecated("Use buildChallenge instead. Removed in 3.0.0.", ReplaceWith("buildChallenge(playerColor, opponentPubkey, nonce, createdAt, initializer)"))
        fun buildPrivateStart(
            opponentPubkey: String,
            playerColor: Color,
            nonce: String = generateNonce(),
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> = buildChallenge(playerColor, opponentPubkey.takeIf { it.length == 64 }, nonce, createdAt, initializer)

        /**
         * Build a move event
         *
         * @param startEventId ID of the game start event
         * @param headEventId ID of the previous move (or start event for first move)
         * @param move The move in SAN notation (e.g., "e4", "Nf3")
         * @param fen Resulting board position in FEN
         * @param history Complete move history including this move
         * @param opponentPubkey Opponent's pubkey for notifications
         * @param drawOffered The move also offers the opponent a draw (`draw_offered`)
         * @param createdAt Event timestamp
         */
        fun buildMove(
            startEventId: String,
            headEventId: String,
            move: String,
            fen: String,
            history: List<String>,
            opponentPubkey: String,
            drawOffered: Boolean,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> {
            val content =
                JesterContent(
                    kind = JesterProtocol.CONTENT_KIND_MOVE,
                    fen = fen,
                    move = move,
                    history = history,
                    drawOffered = drawOffered.takeIf { it },
                )
            return eventTemplate(KIND, JsonMapper.toJson(content), createdAt) {
                // e-tags: [startId, headId]
                gameEventRef(startEventId)
                gameEventRef(headEventId)
                // Tag opponent for notifications (only if valid pubkey)
                if (opponentPubkey.isNotEmpty() && opponentPubkey.length == 64) {
                    jesterOpponent(opponentPubkey)
                }
                initializer()
            }
        }

        fun buildMove(
            startEventId: String,
            headEventId: String,
            move: String,
            fen: String,
            history: List<String>,
            opponentPubkey: String,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> = buildMove(startEventId, headEventId, move, fen, history, opponentPubkey, false, createdAt, initializer)

        /**
         * Build a game end move (includes result in content)
         *
         * This is a move event with additional result/termination fields.
         * Used when the game ends (checkmate, resignation, draw).
         */
        fun buildEndMove(
            startEventId: String,
            headEventId: String,
            move: String?,
            fen: String,
            history: List<String>,
            opponentPubkey: String,
            result: GameResult,
            termination: GameTermination,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<JesterEvent>.() -> Unit = {},
        ): EventTemplate<JesterEvent> {
            val content =
                JesterContent(
                    kind = JesterProtocol.CONTENT_KIND_MOVE,
                    fen = fen,
                    move = move,
                    history = history,
                    result = result.notation,
                    termination = termination.name.lowercase(),
                )
            return eventTemplate(KIND, JsonMapper.toJson(content), createdAt) {
                gameEventRef(startEventId)
                gameEventRef(headEventId)
                // Tag opponent for notifications (only if valid pubkey)
                if (opponentPubkey.isNotEmpty() && opponentPubkey.length == 64) {
                    jesterOpponent(opponentPubkey)
                }
                initializer()
            }
        }

        private fun colorName(color: Color) = if (color == Color.WHITE) "white" else "black"

        private fun generateNonce(): String {
            val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
            return (1..8).map { chars.random() }.joinToString("")
        }
    }
}

/**
 * Helper to check if an event is a Jester chess event
 */
fun Event.isJesterEvent(): Boolean = kind == JesterProtocol.KIND

/**
 * Helper to check if an event is a Jester start event
 */
fun Event.isJesterStartEvent(): Boolean {
    if (kind != JesterProtocol.KIND) return false
    return try {
        val content = JsonMapper.fromJson<JesterContent>(this.content)
        content.kind == JesterProtocol.CONTENT_KIND_START && content.history.isEmpty()
    } catch (e: Exception) {
        false
    }
}

/**
 * Helper to check if an event is a Jester move event
 */
fun Event.isJesterMoveEvent(): Boolean {
    if (kind != JesterProtocol.KIND) return false
    return try {
        val content = JsonMapper.fromJson<JesterContent>(this.content)
        content.kind == JesterProtocol.CONTENT_KIND_MOVE &&
            content.history.isNotEmpty() &&
            tags.gameEventRefCount() == 2
    } catch (e: Exception) {
        false
    }
}

/**
 * Convert a raw Event to JesterEvent if valid
 */
fun Event.toJesterEvent(): JesterEvent? {
    if (kind != JesterProtocol.KIND) return null
    return JesterEvent(id, pubKey, createdAt, tags, content, sig)
}
