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
package com.vitorpamplona.quartz.docs

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.relay.client.NostrClient
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchAll
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.fetchFirst
import com.vitorpamplona.quartz.nip01Core.relay.client.accessories.publishAndConfirm
import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.normalizeRelayUrl
import com.vitorpamplona.quartz.nip01Core.relay.sockets.okhttp.BasicOkHttpWebSocket
import com.vitorpamplona.quartz.nip01Core.signers.NostrSigner
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.store.IEventStore
import com.vitorpamplona.quartz.nip01Core.store.conformance.ConformanceCorpus
import com.vitorpamplona.quartz.nip01Core.store.conformance.StoreConformance
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip17Dm.NIP17Factory
import com.vitorpamplona.quartz.nip19Bech32.toNpub
import com.vitorpamplona.quartz.nip85TrustedAssertions.events.EventAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.events.rank
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ProviderTypes
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.tags.ServiceProviderTag
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.followers
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.hops
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.rank
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderCreationEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderKey
import com.vitorpamplona.quartz.nip99Classifieds.orders.OrderMessageEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentReceiptEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.PaymentRequestEvent
import com.vitorpamplona.quartz.nip99Classifieds.orders.tags.OrderItemTag
import okhttp3.OkHttpClient

/**
 * The code blocks of the agent skill Quartz ships for its dependents
 * (quartz/agent-skill/quartz/SKILL.md and its references/), compiled. Other projects copy that
 * skill into their agents, so its code is what their agents write. DocSnippetsTest fails when one
 * of its blocks is not found here verbatim, so edit a sample here first and copy it into the skill
 * after `spotlessApply` has formatted it. The skill's imports are checked against this file's.
 * Nothing calls these functions: compiling them is the check.
 */
@Suppress("unused", "UNUSED_VARIABLE", "UNUSED_PARAMETER")
private object AgentSkillSamples {
    suspend fun read(pubkey: String) {
        val okHttp = OkHttpClient()
        val client = NostrClient(BasicOkHttpWebSocket.Builder { okHttp })

        val notes = client.fetchAll("wss://nos.lol", Filter(kinds = listOf(1), authors = listOf(pubkey), limit = 20))
        val profile = client.fetchFirst("wss://nos.lol", Filter(kinds = listOf(MetadataEvent.KIND), authors = listOf(pubkey)))
        println("${notes.size} notes; has profile: ${profile != null}")

        client.disconnect()
    }

    suspend fun post(client: NostrClient) {
        val keys = KeyPair() // random; pass privKey = … to load an existing key
        val signer = NostrSignerInternal(keys)
        println("npub: ${keys.pubKey.toNpub()}")

        val event = signer.sign(TextNoteEvent.build("Hello from Quartz"))
        check(event.verify())

        val accepted = client.publishAndConfirm(event, setOf("wss://nos.lol".normalizeRelayUrl()))
        println("accepted by at least one relay: $accepted")
    }

    suspend fun trustedAssertions(
        providerPubKey: HexKey,
        relay: NormalizedRelayUrl,
        signer: NostrSigner,
        subjectPubKey: HexKey,
        providerSigner: NostrSigner,
        targetEventId: HexKey,
    ) {
        val tag = ServiceProviderTag(ProviderTypes.rank, providerPubKey, relay)
        val list = TrustProviderListEvent.create(tag, isPrivate = false, signer)
        val updated = TrustProviderListEvent.add(list, tag, isPrivate = false, signer)

        val card =
            UserAssertionEvent.create(
                targetUser = subjectPubKey,
                signer = providerSigner,
                publicInitializer = {
                    rank(87)
                    followers(1234)
                    hops(2)
                },
            )

        // 30383/30384/30385 have build() only: sign the template yourself.
        val eventCard = signer.sign(EventAssertionEvent.build(targetEventId) { rank(12) })
    }

    suspend fun conformance(
        reference: IEventStore,
        candidate: IEventStore,
    ) {
        val corpus = ConformanceCorpus.generate(ConformanceCorpus.Config(size = 5_000))
        StoreConformance.load(reference, corpus) // EventStore(null)
        StoreConformance.load(candidate, corpus) // yours
        val report = StoreConformance.compare(reference, candidate, StoreConformance.battery(corpus))
        check(report.ok) { report.summary() }
    }

    suspend fun order(
        client: NostrClient,
        signer: NostrSigner,
        listing: ClassifiedsEvent,
        totalInSats: Long,
        dmRelays: suspend (HexKey) -> Set<NormalizedRelayUrl>,
    ) {
        if (!listing.isPurchasable()) return

        val order = OrderCreationEvent.build(PTag(listing.pubKey), listOf(OrderItemTag(listing.address(), 1)), totalInSats)

        // Wrapped, never signed: `signer.sign(order)` would publish a repost with the buyer's address in it.
        NIP17Factory().createOrderNIP17(order, signer).wraps.forEach { wrap ->
            wrap.recipientPubKey()?.let { client.publish(wrap, dmRelays(it)) }
        }
    }

    fun read(
        rumor: Event,
        amountsAsked: Map<OrderKey, Long>,
    ) {
        if (rumor !is OrderMessageEvent) return
        val order = rumor.orderKeysIn { it in amountsAsked }.singleOrNull() ?: return
        if (!rumor.isAuthorizedIn(order) || rumor.problems().isNotEmpty()) return

        when (rumor) {
            is PaymentRequestEvent -> {
                val payable = rumor.paymentOptions().filter { rumor.optionProblems(it).isEmpty() }
                println("ask the user to approve one of ${payable.size}")
            }

            is PaymentReceiptEvent -> {
                rumor.paymentProofs().forEach { proof ->
                    println("${proof.identity()}: ${rumor.proofProblems(proof, amountsAsked.getValue(order))}")
                }
            }

            else -> {
                println(rumor.content)
            }
        }
    }
}
