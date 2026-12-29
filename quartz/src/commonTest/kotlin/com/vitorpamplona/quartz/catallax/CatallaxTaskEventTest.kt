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
package com.vitorpamplona.quartz.catallax

import com.vitorpamplona.quartz.catallax.task.CatallaxTaskContent
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxFundingType
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTarget
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.catallax.task.tags.PayoutTag
import com.vitorpamplona.quartz.experimental.fitness.workout.ExerciseTemplateEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * Catallax task proposals (kind 33401) as the apps publish them. The fixtures are real events from
 * relay.grantless.org, fetched 2026-12-28.
 */
class CatallaxTaskEventTest {
    private val vinney = "2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"

    /** canvasstr.org: crowdfunded through a NIP-75 goal, no arbiter service. */
    private val botFarmHunting =
        """{"id":"8026fa6557da23aaeb0a46232310d9e60fbe809675edaf728311a6737f2dbf86","pubkey":"2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331","created_at":1798489803,"kind":33401,"tags":[["d","bot-farm-hunting-722964"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["amount","10000"],["t","catallax"],["status","proposed"],["funding_type","crowdfunding"],["goal","e9cb1989811a767368387b05da4ecc3434e9046feb7ce16dd7e136ca4e57db9c"],["t","canvasstr"],["campaign","curation"],["target","39998:2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331:bad-actors-34k8gm","wss://dcosl.brainstorm.world/relay","item"],["rate","250"],["payout","streaming"],["since","1798489722"],["client","canvasstr.org"]],"content":"{\"title\":\"Bot Farm Hunting\",\"description\":\"Apply the 'Bad Actor' tag to npubs that participate in activity that contributes to spam, scams and impersonation.\",\"requirements\":\"Identification of accounts who contribute to or run bot farms and other spammy activities\"}","sig":"727d65c2f258a3f39c99ef593789b054fb4677fd0080c76bfe0b7a888cf24181af74a63472ea5b3c568f71a0ee2818ca651f39b039bfa1845fed944ef14d9af4"}"""

    /** Gleaner: one patron, an arbiter service, the `open` status the draft does not list. */
    private val podcasters =
        """{"id":"c2450380728a67357432e702b07ac2d26931673dbeec0fd5684976a0036d13ec","pubkey":"2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331","created_at":1788981458,"kind":33401,"tags":[["d","tag-some-podcasters-334069"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["a","33400:2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331:testing-in-prod-arbiter-service"],["amount","8000"],["t","catallax"],["status","open"],["funding_type","single"],["t","gleaner"],["campaign","curation"],["target","39999:e5272de914bd301755c439b88e6959a43c9d2664831f093c51e9c799a16a102f:podcaster","wss://tags.brainstorm.world/relay","profile-tag","2f6a8652bde6fb5a974d6e06e4eae3b4f130140fd170b2686a291463f47a7451"],["rate","250"],["payout","streaming"],["since","1788981334"],["client","gleaner-three.vercel.app"]],"content":"{\"title\":\"Tag some Podcasters!\",\"description\":\"Help build the decentralized list of podcasters on nostr\",\"requirements\":\"A NIP-05-verified npub belonging to an individual or entity that hosts or otherwise distributes a podcast of any kind.\"}","sig":"8d788afb5670ee74043aad54a383f5f56fd60bbd9c32ef954012a1c6f70b58dbcfaecb82afec750f4222921a42a929a4083c0af9b655d7d08c65cf3c0e6ff12b"}"""

    /** grantless.org: a deadline in the content and an `r` link. */
    private val prodTest =
        """{"id":"d5ab59324f34d357048a5269848b7ce8d39d5f3ada9acbe5b5996402336cf2a4","pubkey":"2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331","created_at":1780946825,"kind":33401,"tags":[["d","prod-test-308497"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["a","33400:2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331:testing-in-prod-arbiter-service"],["amount","1000"],["t","catallax"],["status","proposed"],["funding_type","crowdfunding"],["r","https://catallax.network"],["goal","fc4f36948026633bc138eec16582e0c63847c248dc5dc61357afac5161747c85"],["client","grantless-fq93y6fgm-vinney-cavallos-projects-b5d39775.vercel.app"]],"content":"{\"title\":\"Prod test (edited)\",\"description\":\"Testing in prod / replacing events in prod\",\"requirements\":\"crowdfund works with real zaps. thanks yodl\",\"deadline\":1782777600}","sig":"77bf8a589f5467537dd685f6fe8002f169e6f25d8cf7f0d8b831cb583f41d979175105987dc09b08b1bfe7f9ba9243659916aca3da727a514d10ff134aeffc4e"}"""

    private fun parse(json: String) = assertIs<CatallaxTaskEvent>(Event.fromJson(json))

    @Test
    fun readsCrowdfundedTask() {
        val task = parse(botFarmHunting)
        assertEquals("bot-farm-hunting-722964", task.dTag())
        assertEquals("Bot Farm Hunting", task.title())
        assertEquals("Apply the 'Bad Actor' tag to npubs that participate in activity that contributes to spam, scams and impersonation.", task.description())
        assertEquals("Identification of accounts who contribute to or run bot farms and other spammy activities", task.requirements())
        assertNull(task.deadline())
        assertEquals(10000L, task.amountInSats())
        assertEquals(CatallaxTaskStatus.PROPOSED, task.status())
        assertEquals(CatallaxFundingType.CROWDFUNDING, task.fundingType())
        assertEquals(listOf("catallax", "canvasstr"), task.topics())
        assertEquals(vinney, task.patron()?.pubKey)
        assertEquals(vinney, task.arbiter()?.pubKey)
        assertNull(task.worker())
        assertNull(task.arbiterService())
        assertEquals("e9cb1989811a767368387b05da4ecc3434e9046feb7ce16dd7e136ca4e57db9c", task.zapGoalId())
        assertEquals(listOf("e9cb1989811a767368387b05da4ecc3434e9046feb7ce16dd7e136ca4e57db9c"), task.linkedEventIds())
        val list = "39998:$vinney:bad-actors-34k8gm"
        assertEquals(listOf(list), task.linkedAddressIds())
        val target = task.target()!!
        assertEquals(list, target.addressId())
        assertEquals("wss://dcosl.brainstorm.world/relay", target.relayHint?.url)
        assertEquals(CatallaxTarget.TYPE_ITEM, target.type)
        assertNull(target.eventId)
        assertEquals("curation", task.campaign())
        assertEquals(250L, task.rateInSats())
        assertEquals(PayoutTag.STREAMING, task.payout())
        assertEquals(1798489722L, task.since())
        assertEquals(listOf(list), task.addressHints().map { it.addressId })
        assertEquals(listOf(vinney, vinney), task.linkedPubKeys())
    }

    @Test
    fun readsSinglePatronTaskWithArbiterService() {
        val task = parse(podcasters)
        assertEquals("Tag some Podcasters!", task.title())
        assertEquals(CatallaxTaskStatus.OPEN, task.status())
        assertEquals(CatallaxFundingType.SINGLE, task.fundingType())
        assertEquals(8000L, task.amountInSats())
        val service = "33400:$vinney:testing-in-prod-arbiter-service"
        assertEquals(service, task.arbiterServiceAddressId())
        val tag = "39999:e5272de914bd301755c439b88e6959a43c9d2664831f093c51e9c799a16a102f:podcaster"
        assertEquals(listOf(service, tag), task.linkedAddressIds())
        assertNull(task.zapGoalId())
        assertEquals(CatallaxTarget.TYPE_PROFILE_TAG, task.target()?.type)
        // The target's version is the only event the task links to.
        assertEquals(listOf("2f6a8652bde6fb5a974d6e06e4eae3b4f130140fd170b2686a291463f47a7451"), task.linkedEventIds())
    }

    @Test
    fun readsDeadlineAndUrl() {
        val task = parse(prodTest)
        assertEquals(1782777600L, task.deadline())
        assertEquals("https://catallax.network", task.url())
        assertEquals("Prod test (edited)\nTesting in prod / replacing events in prod\ncrowdfund works with real zaps. thanks yodl", task.indexableContent())
    }

    @Test
    fun exerciseTemplatesStayExerciseTemplates() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val exercise = signer.sign(ExerciseTemplateEvent.build("Bench Press", "Lie down and press.", listOf("weight", "reps"), listOf("kg", "count")))
            assertIs<ExerciseTemplateEvent>(EventFactory.create(exercise.id, exercise.pubKey, exercise.createdAt, exercise.kind, exercise.tags, exercise.content, exercise.sig))
        }

    @Test
    fun builderParsesBack() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val arbiter = PTag(vinney)
            val service = ATag(33400, vinney, "svc", null)
            val signed =
                signer.sign(
                    CatallaxTaskEvent.build(
                        patron = PTag(signer.pubKey),
                        title = "Write docs",
                        amountInSats = 5000,
                        description = "Document the API",
                        requirements = "A README",
                        deadline = 1800000000,
                        arbiter = arbiter,
                        arbiterService = service,
                        fundingType = CatallaxFundingType.CROWDFUNDING,
                        zapGoal = "e9cb1989811a767368387b05da4ecc3434e9046feb7ce16dd7e136ca4e57db9c",
                        topics = listOf("docs"),
                        url = "https://example.com/task",
                        dTag = "write-docs",
                    ),
                )
            val task = assertIs<CatallaxTaskEvent>(EventFactory.create(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig))
            assertEquals(CatallaxTaskContent("Write docs", "Document the API", "A README", 1800000000), task.taskContent())
            assertEquals(5000L, task.amountInSats())
            assertEquals(signer.pubKey, task.patron()?.pubKey)
            assertEquals(vinney, task.arbiter()?.pubKey)
            assertEquals(service.toTag(), task.arbiterServiceAddressId())
            assertEquals(CatallaxTaskStatus.PROPOSED, task.status())
            assertEquals(CatallaxFundingType.CROWDFUNDING, task.fundingType())
            assertEquals(listOf("catallax", "docs"), task.topics())
            assertEquals("https://example.com/task", task.url())
            assertEquals("write-docs", task.dTag())
        }

    @Test
    fun lenientContent() {
        assertEquals(CatallaxTaskContent.EMPTY, CatallaxTaskContent.parse("not json"))
        assertEquals(CatallaxTaskContent.EMPTY, CatallaxTaskContent.parse("{\"title\": 3, \"deadline\": \"soon\"}"))
    }
}
