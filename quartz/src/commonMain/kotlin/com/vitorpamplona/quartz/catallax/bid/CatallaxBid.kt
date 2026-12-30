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
package com.vitorpamplona.quartz.catallax.bid

import androidx.compose.runtime.Immutable
import com.vitorpamplona.quartz.catallax.bid.tags.BidTag
import com.vitorpamplona.quartz.catallax.bid.tags.CatallaxBidAmount
import com.vitorpamplona.quartz.catallax.bid.tags.EtaTag
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip01Core.core.fastAny
import com.vitorpamplona.quartz.nip01Core.core.fastFirstNotNullOfOrNull
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.eventTemplate
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip22Comments.replyAddress
import com.vitorpamplona.quartz.nip22Comments.replyAuthor
import com.vitorpamplona.quartz.nip22Comments.replyEvent
import com.vitorpamplona.quartz.nip22Comments.replyKind
import com.vitorpamplona.quartz.nip22Comments.rootAddress
import com.vitorpamplona.quartz.nip22Comments.rootAuthor
import com.vitorpamplona.quartz.nip22Comments.rootEvent
import com.vitorpamplona.quartz.nip22Comments.rootKind
import com.vitorpamplona.quartz.utils.TimeUtils

/**
 * A worker's bid on a Catallax task, as rfp.land writes it: a NIP-22 comment (kind 1111) on the
 * task whose `bid` tag says what the worker asks to be paid and whose `eta` says when the work
 * will be delivered. The comment's text is the pitch. The draft leaves applying out of band; a
 * bid is how a patron learns who wants the task and picks a worker.
 */
@Immutable
data class CatallaxBid(
    val amount: CatallaxBidAmount,
    val eta: Long?,
) {
    fun amountInSats(): Long? = amount.inSats()

    companion object {
        /**
         * A bid of [amountInSats] on [task], with [message] as its pitch. The bid points at the
         * task's address under its patron, where the apps look for bids, even when [task] is a
         * version its arbiter or worker signed; the `E`/`e` cite that version.
         */
        fun build(
            task: EventHintBundle<CatallaxTaskEvent>,
            message: String,
            amountInSats: Long,
            eta: Long? = null,
            createdAt: Long = TimeUtils.now(),
            initializer: TagArrayBuilder<CommentEvent>.() -> Unit = {},
        ) = eventTemplate(CommentEvent.KIND, message, createdAt) {
            val event = task.event
            val address = event.patronAddress().toValue()
            val patron = event.patronKey()
            val patronRelay = task.authorHomeRelay.takeIf { event.isPatronsVersion() }

            rootAddress(address, task.relay)
            rootEvent(event.id, task.relay, event.pubKey)
            rootKind(event.kind)
            rootAuthor(patron, patronRelay)

            replyAddress(address, task.relay)
            replyEvent(event.id, task.relay, event.pubKey)
            replyKind(event.kind)
            replyAuthor(patron, patronRelay)

            catallaxBid(CatallaxBidAmount(amountInSats, CatallaxBidAmount.SAT), eta)
            initializer()
        }
    }
}

/** The bid this comment makes, if it carries a `bid` tag. */
fun TagArray.catallaxBid(): CatallaxBid? {
    val amount = fastFirstNotNullOfOrNull(BidTag::parse) ?: return null
    return CatallaxBid(amount, fastFirstNotNullOfOrNull(EtaTag::parse))
}

fun TagArray.isCatallaxBid() = fastAny { BidTag.parse(it) != null }

/** The bid [CommentEvent] makes on a Catallax task, if it is one. */
fun CommentEvent.catallaxBid(): CatallaxBid? = tags.catallaxBid()

fun TagArrayBuilder<CommentEvent>.catallaxBid(
    amount: CatallaxBidAmount,
    eta: Long?,
) {
    addUnique(BidTag.assemble(amount))
    eta?.let { addUnique(EtaTag.assemble(it)) }
}
