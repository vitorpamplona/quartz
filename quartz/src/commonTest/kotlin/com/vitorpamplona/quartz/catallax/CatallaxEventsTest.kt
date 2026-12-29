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

import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterContent
import com.vitorpamplona.quartz.catallax.arbiter.CatallaxArbiterEvent
import com.vitorpamplona.quartz.catallax.arbiter.tags.CatallaxFeeType
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.conclusion.UnrecognizedKind3402Event
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTarget
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.utils.EventFactory
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Catallax's role markers, arbiter announcements (kind 33400) and task conclusions (kind 3402) as
 * canvasstr.org, Gleaner, grantless.org and rfp.land publish them. The fixtures are real events
 * from relay.grantless.org, fetched 2026-12-29.
 */
class CatallaxEventsTest {
    private val vinney = "2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"

    /** rfp.land: roles in the fourth slot, the worker's `p` after the other tags, a `bid`. */
    private val rfpTask =
        """{"id":"56eb9a1d3d3b23a2a2c5fc42720eeb049637ab10dfe66999c4efd913a7b94665","pubkey":"d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f","created_at":1793593961,"kind":33401,"tags":[["d","sample-e2e-f02c0aa7"],["p","d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f","","patron"],["p","62246e3bff3e51e05a783294abd13e5f9236e435b4ae22db306c99c735c32919","","arbiter"],["a","33400:62246e3bff3e51e05a783294abd13e5f9236e435b4ae22db306c99c735c32919:default",""],["amount","21000"],["t","docs"],["t","e2e"],["client","rfp.land"],["t","rfp-demo"],["L","rfp.land"],["l","demo","rfp.land"],["p","b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e","","worker"],["status","in_progress"],["e","91a9958a7f251cbb462e4ed981b05ebe09cd581ae91f63db524a732fb9f9b636","","bid"]],"content":"{\"title\":\"SAMPLE (e2e): write a short README\",\"description\":\"SAMPLE e2e test task from throwaway keys. Safe to ignore.\",\"requirements\":\"Deliver a public URL.\",\"deadline\":1794803549}","sig":"a8836048c9c49e930f998bf5f6f52bdd4981d68743fbf9280bdc757779b62e4539ec6b6e83f01a502891efbc1986105b2b9923bc811e8a6bbc82f1d6304718c1"}"""

    /** canvasstr.org: a campaign with two targets, a list header and a Brainstorm tag. */
    private val twoTargets =
        """{"id":"6a0af9ffb4dd1fefef8166ac6bede37cd896e9ac54c8aaed9515a4cf48a6f3da","pubkey":"a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602","created_at":1788987955,"kind":33401,"tags":[["d","test-new-list-897393"],["p","a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602"],["p","a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602"],["amount","10000"],["t","catallax"],["status","open"],["funding_type","single"],["t","canvasstr"],["campaign","curation"],["target","39998:a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602:restaurants-n9mmff","wss://dcosl.brainstorm.world/relay","item"],["target","39999:e5272de914bd301755c439b88e6959a43c9d2664831f093c51e9c799a16a102f:podcaster","wss://tags.brainstorm.world/relay","profile-tag","2f6a8652bde6fb5a974d6e06e4eae3b4f130140fd170b2686a291463f47a7451"],["rate","500"],["payout","streaming"],["since","1788987897"]],"content":"{\"title\":\"Test new list\",\"description\":\"testing\",\"requirements\":\"\"}","sig":"34629a2f98ef88a030a17ca8b4bca3046f94368c67af1dde9b16c258a073da8df7fcd79c2ec6d8d0637cdddf7096de639be77a541d1d1c3ed09294a2513858ad"}"""

    /** rfp.land: a percentage fee with about and policy in the content. */
    private val rfpArbiter =
        """{"id":"19da28b33f0f437bc7e0652a37f4cc9713efd56bcb93a79c161d67f86a8751f1","pubkey":"07f08f055f93d1e0c1d92b6124b21a84009bace125e9ce03559cfa0d200264b0","created_at":1788580621,"kind":33400,"tags":[["d","default"],["p","07f08f055f93d1e0c1d92b6124b21a84009bace125e9ce03559cfa0d200264b0"],["t","web"],["t","docs"],["fee_type","percentage"],["fee_amount","0.05"],["client","rfp.land"],["t","rfp-demo"],["L","rfp.land"],["l","demo","rfp.land"]],"content":"{\"name\":\"SAMPLE arbiter service\",\"about\":\"Sample arbiter for the rfp.land demo. Reviews deliverables against the stated requirements.\",\"policy_text\":\"SAMPLE policy: the arbiter checks the deliverable against the written requirements and concludes within 3 days of delivery.\"}","sig":"66378d8343ee10fbdaed8b581c3e6153565e3d25fe3376490bf08fe5ac875928a0bf977aae126633af37e37154266ac420bf2e14cade9842ae4374faadb556c6"}"""

    /** grantless.org: a 10 % fee. */
    private val grantlessArbiter =
        """{"id":"a463f2d5e1ab4d7c6c616cd3962fdbf1de7f27a188ba11976c1de549fc7ba0cc","pubkey":"a87c9bfc4570fe15afdda6c0095ade2d74fb14e3294bff37a965522983bda6a8","created_at":1786080470,"kind":33400,"tags":[["d","trust-me-bro-escrow-service"],["p","a87c9bfc4570fe15afdda6c0095ade2d74fb14e3294bff37a965522983bda6a8"],["t","catallax"],["fee_type","percentage"],["fee_amount","0.1"],["client","www.grantless.org"]],"content":"{\"name\":\"Trust me bro escrow\"}","sig":"029ff23ea9ae2c8d0b6c68e03ed8315209334ad214a2f8a66ef3d528d528291a9ea3c0d80eb72868637706c7ce27b4bf7614b3596229a59f39446accdcf5c377"}"""

    /** grantless.org: a flat fee of 1000 sats. */
    private val flatArbiter =
        """{"id":"b0238b6a3f2a15a40e0a4e10cc617111c9ed7c25033bc80e6cfe8bc7867d8b01","pubkey":"d08bc78cfec4fcf8166582c85669bcb4200c4427f18d763d47e097fd0f4eea57","created_at":1782574848,"kind":33400,"tags":[["d","quads-service"],["p","d08bc78cfec4fcf8166582c85669bcb4200c4427f18d763d47e097fd0f4eea57"],["t","catallax"],["fee_type","flat"],["fee_amount","1000"],["client","www.grantless.org"]],"content":"{\"name\":\"Quads\"}","sig":"99132dfe794d2032ed52f4a5fb8b384b2c5d049bd73375da7c18a9e213e89e49b65ce9704d69efda4233f05e54e61c68f3bcdc9fa0d91044d87183130cfa8242"}"""

    /** rfp.land: concludes [rfpTask] with role markers, a dry-run payment and the amount. */
    private val rfpConclusion =
        """{"id":"7cb081c45dfe002bbc7163b3c04b683b482345a0f35c008432f589f0f02e46a3","pubkey":"d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f","created_at":1793593965,"kind":3402,"tags":[["e","3902a6bb7807526331ccdfe96049fd4bd45323bc7e9bc84745a380596e7844bc",""],["p","d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f","","patron"],["p","62246e3bff3e51e05a783294abd13e5f9236e435b4ae22db306c99c735c32919","","arbiter"],["p","b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e","","worker"],["resolution","successful"],["a","33401:d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f:sample-e2e-f02c0aa7",""],["payment","dry-run"],["amount","21000"],["client","rfp.land"],["t","rfp-demo"],["L","rfp.land"],["l","demo","rfp.land"]],"content":"{\"resolution_details\":\"SAMPLE (e2e): deliverable met the requirements.\"}","sig":"b95fb79531b77d23f97878a407550e0cdfbf60bcc58b5e3c8ce3675000640d267a0c549e660bedb34cfb58bb9af1cd3fabccec41dde1416944cb3cd50d8f963f"}"""

    /** canvasstr.org: pays one contribution to the podcasters campaign. */
    private val canvasstrConclusion =
        """{"id":"cfeff8730e9c871aeb8beb076b65871bee7a400610f6c5e4896ff5d23e51117f","pubkey":"2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331","created_at":1791515027,"kind":3402,"tags":[["e","e65fa10c86c2d8c514ce1c2ad02aac52b944a0f534f81f7cad7aa7e70074de0a"],["e","c2450380728a67357432e702b07ac2d26931673dbeec0fd5684976a0036d13ec"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","9f30eb3527f42fa6282cde25673a93cbe0cb90a20629e478dd04292fc86b2cd1"],["resolution","successful"],["a","33401:2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331:tag-some-podcasters-334069"],["t","catallax"],["t","canvasstr"],["contribution","39999:9f30eb3527f42fa6282cde25673a93cbe0cb90a20629e478dd04292fc86b2cd1:profile-tag-podcaster-79f47924-9f30eb35","wss://relay.grantless.org"],["e","adf090f19a057fdf91e3fa6669c9d363e2ceb7c7d467c1b4d79951ac02e1b6ad","wss://relay.grantless.org","contribution"],["client","canvasstr.org"]],"content":"{\"resolution_details\":\"\"}","sig":"a7e486038f6a8a630f771da2f7b7b72e0e417329df53ed3a4a0ec38be8543fcd88e6c6e4c53335af4c3fb0829a4b8867efc7870c893092ee5f9898324b0a7b29"}"""

    /** canvasstr.org: closes a campaign for good. */
    private val campaignFinal =
        """{"id":"bbae0f66863d8281fcb66592cbcc3e90725a8235633fb8a28b0fcfdcbe75e56d","pubkey":"2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331","created_at":1798512857,"kind":3402,"tags":[["e","4b75468f20a8bc9014dabebc06f35ba4a703a968bccbe66b0a43bd096ebb7975"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["p","2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331"],["resolution","cancelled"],["a","33401:2efaa715bbb46dd5be6b7da8d7700266d11674b913b8178addb5c2e63d987331:bot-farm-hunting-828297"],["t","catallax"],["t","canvasstr"],["campaign_final","1"],["client","canvasstr.org"]],"content":"{\"resolution_details\":\"\"}","sig":"8b97f20de2968f950bf425ecc15e38fd7b7d1d25eefe1a6fb61c38a4128e6f4bfbce17d838d7568bbbb89f4cc3f01b2c9105ee723205a62bb0daaefc7337654a"}"""

    /** Gleaner: pays one contribution; patron, arbiter and worker are three people. */
    private val gleanerConclusion =
        """{"id":"7a47eada4f6e90fa2fa1ca040ff7e2a4141980f59566049bd2b9d65cbc736be4","pubkey":"a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602","created_at":1788898481,"kind":3402,"tags":[["e","4c77236eeb30bb7360f7d414eb9a52cbff3c7383b550261eab90a82dda6db6ca"],["e","de2e8526ac9c9f8f16753f1d96966e34dc03fa1f8f44f867c3afced49a10ca15"],["p","0037e89163dd4d1c81b1542d7726439202f81c88c12f874a699b7ff816cca7de"],["p","a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602"],["p","b83a28b7e4e5d20bd960c5faeb6625f95529166b8bdb045d42634a2f35919450"],["resolution","successful"],["a","33401:0037e89163dd4d1c81b1542d7726439202f81c88c12f874a699b7ff816cca7de:github-accounts-bounty"],["t","catallax"],["t","gleaner"],["contribution","39999:b83a28b7e4e5d20bd960c5faeb6625f95529166b8bdb045d42634a2f35919450:wds4-t11b3n","wss://relay.grantless.org"],["e","9afa0873cd90ab79121476c8e1340d92b502e727768a341f2f61b99891283f9b","wss://relay.grantless.org","contribution"]],"content":"{\"resolution_details\":\"\"}","sig":"3e2bce43b66db8f99da99b0482260f4b2f761336006469f2aa297856d52f0aa5642e2510c880590fe2cf8a9cd999bf5ffebacf68893aeb30fffc84369de60696"}"""

    /** wot-pay: a payment request on the same kind. */
    private val wotPay =
        """{"id":"b945fc9f4c66aa245cdc03897008d86ea0d5d344f9c91e2dda5cbaa4a9362427","pubkey":"839ada22da8bdedd025d7b34602b249ea20927f34fae2feeb1dd648b055b81ba","created_at":1791361653,"kind":3402,"tags":[["t","wot-pay"],["e","fea59ee438fe726bd44468baafa6540c1b128a4afc83faa1540bc53257246e19","","root"],["p","930059937c65bac32f81111b4194c9629d6c1417567b91b6c94f12e05f9ee87f"]],"content":"{\"v\":1,\"receive\":{\"method\":\"lightning\",\"address\":\"Chantaltermite41@blitzwalletapp.com\"}}","sig":"b2610aa1f2cb276de43ace2ee316ade02641bc2ee79f4a7a03ee0f5ab07099cadaa72dc2cec9974a39793636648bdea401ef46caaad6813962f579f5ccec2a38"}"""

    /** Gleaner's relay probe: no tags at all. */
    private val emptyProbe =
        """{"id":"a5e055189152c257398213e42beb1ecdc3b66c7fe26269f428743d126f0abf45","pubkey":"cb485e509e9b9cafea4f8e6276e8e9abe36cc77896f42650adf6c51e448a2880","created_at":1788897792,"kind":3402,"tags":[],"content":"gleaner relay probe","sig":"77c6a59b884cff63fe9abcaab9da794bff6330bcbc51e43ee97c19c012e635f6cb8418c88ae4c9be0ba0c9e070465fe117ea406a9a862d1f2470853de60e9e2d"}"""

    @Test
    fun readsRoleMarkersOverPosition() {
        val task = assertIs<CatallaxTaskEvent>(Event.fromJson(rfpTask))
        assertEquals("d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f", task.patron()?.pubKey)
        assertEquals("62246e3bff3e51e05a783294abd13e5f9236e435b4ae22db306c99c735c32919", task.arbiter()?.pubKey)
        assertEquals("b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e", task.worker()?.pubKey)
        assertEquals(CatallaxRole.WORKER, task.participant(CatallaxRole.WORKER)?.role)
        assertEquals(CatallaxTaskStatus.IN_PROGRESS, task.status())
        assertEquals(listOf("91a9958a7f251cbb462e4ed981b05ebe09cd581ae91f63db524a732fb9f9b636"), task.bidIds())
        // A `bid` is not a funding receipt.
        assertEquals(emptyList(), task.fundingReceiptIds())
        assertEquals(emptyList(), task.conclusionIds())
        assertEquals(MarkedEventTag.BID, task.eventRefs().single().marker)
        assertEquals(1794803549L, task.deadline())
    }

    @Test
    fun markedTasksDoNotFallBackToPosition() {
        // The patron is marked but the second `p` is not: it is not taken for the arbiter.
        val patron = "d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f"
        val tags = arrayOf(arrayOf("p", patron, "", "patron"), arrayOf("p", vinney), arrayOf("status", "proposed"))
        val task = assertIs<CatallaxTaskEvent>(EventFactory.create<Event>("0", patron, 0, CatallaxTaskEvent.KIND, tags, "", ""))
        assertEquals(patron, task.patron()?.pubKey)
        assertNull(task.arbiter())
    }

    @Test
    fun readsEveryTarget() {
        val task = assertIs<CatallaxTaskEvent>(Event.fromJson(twoTargets))
        val author = "a6886d70bfd9ec73ae2f7969258f90a982bd487b461f768c43c276e3384d0602"
        val list = "39998:$author:restaurants-n9mmff"
        val tag = "39999:e5272de914bd301755c439b88e6959a43c9d2664831f093c51e9c799a16a102f:podcaster"
        assertEquals(listOf(list, tag), task.targets().map { it.addressId() })
        assertEquals(listOf(CatallaxTarget.TYPE_ITEM, CatallaxTarget.TYPE_PROFILE_TAG), task.targets().map { it.type })
        assertEquals(list, task.target()?.addressId())
        assertEquals(listOf(list, tag), task.linkedAddressIds())
        assertEquals(listOf("2f6a8652bde6fb5a974d6e06e4eae3b4f130140fd170b2686a291463f47a7451"), task.linkedEventIds())
        assertEquals(500L, task.rateInSats())
    }

    @Test
    fun readsPercentageArbiter() {
        val arbiter = assertIs<CatallaxArbiterEvent>(Event.fromJson(rfpArbiter))
        val key = "07f08f055f93d1e0c1d92b6124b21a84009bace125e9ce03559cfa0d200264b0"
        assertEquals("SAMPLE arbiter service", arbiter.name())
        assertEquals("Sample arbiter for the rfp.land demo. Reviews deliverables against the stated requirements.", arbiter.about())
        assertTrue(arbiter.policyText()!!.startsWith("SAMPLE policy:"))
        assertNull(arbiter.policyUrl())
        assertEquals(key, arbiter.arbiter()?.pubKey)
        assertEquals(listOf(key), arbiter.linkedPubKeys())
        assertEquals(CatallaxFeeType.PERCENTAGE, arbiter.feeType())
        assertEquals("0.05", arbiter.feeAmount())
        assertEquals(0.05, arbiter.feeFraction())
        assertNull(arbiter.flatFeeInSats())
        assertEquals(listOf("web", "docs", "rfp-demo"), arbiter.topics())
        assertEquals("default", arbiter.dTag())
        // Tasks name the service by this address.
        assertEquals("33400:$key:default", arbiter.addressTag())
        assertEquals(listOfNotNull(arbiter.name(), arbiter.about(), arbiter.policyText()).joinToString("\n"), arbiter.indexableContent())
    }

    @Test
    fun readsFeeAmountsByType() {
        assertEquals(0.1, assertIs<CatallaxArbiterEvent>(Event.fromJson(grantlessArbiter)).feeFraction())
        val flat = assertIs<CatallaxArbiterEvent>(Event.fromJson(flatArbiter))
        assertEquals("Quads", flat.name())
        assertEquals(CatallaxFeeType.FLAT, flat.feeType())
        assertEquals(1000L, flat.flatFeeInSats())
        assertNull(flat.feeFraction())
    }

    @Test
    fun readsRfpConclusion() {
        val conclusion = assertIs<CatallaxTaskConclusionEvent>(Event.fromJson(rfpConclusion))
        val task = "33401:d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f:sample-e2e-f02c0aa7"
        assertEquals(CatallaxResolution.SUCCESSFUL, conclusion.resolution())
        assertEquals("SAMPLE (e2e): deliverable met the requirements.", conclusion.resolutionDetails())
        assertEquals(task, conclusion.taskAddressId())
        assertEquals("d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f", conclusion.patron()?.pubKey)
        assertEquals("62246e3bff3e51e05a783294abd13e5f9236e435b4ae22db306c99c735c32919", conclusion.arbiter()?.pubKey)
        assertEquals("b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e", conclusion.worker()?.pubKey)
        assertEquals("dry-run", conclusion.payment())
        assertEquals(21000L, conclusion.paidInSats())
        assertFalse(conclusion.isCampaignFinal())
        assertNull(conclusion.contribution())
        assertEquals(listOf("3902a6bb7807526331ccdfe96049fd4bd45323bc7e9bc84745a380596e7844bc"), conclusion.referencedEventIds())
        assertEquals(listOf(task), conclusion.linkedAddressIds())
    }

    @Test
    fun readsCurationConclusions() {
        val canvasstr = assertIs<CatallaxTaskConclusionEvent>(Event.fromJson(canvasstrConclusion))
        val worker = "9f30eb3527f42fa6282cde25673a93cbe0cb90a20629e478dd04292fc86b2cd1"
        val contribution = "39999:$worker:profile-tag-podcaster-79f47924-9f30eb35"
        assertEquals(CatallaxResolution.SUCCESSFUL, canvasstr.resolution())
        assertNull(canvasstr.resolutionDetails())
        assertEquals(vinney, canvasstr.patron()?.pubKey)
        assertEquals(vinney, canvasstr.arbiter()?.pubKey)
        assertEquals(worker, canvasstr.worker()?.pubKey)
        assertEquals(contribution, canvasstr.contribution()?.addressId())
        assertEquals("wss://relay.grantless.org/", canvasstr.contribution()?.relayHint?.url)
        assertEquals(listOf("adf090f19a057fdf91e3fa6669c9d363e2ceb7c7d467c1b4d79951ac02e1b6ad"), canvasstr.contributionVersionIds())
        // The payout receipt and the task version.
        assertEquals(
            listOf("e65fa10c86c2d8c514ce1c2ad02aac52b944a0f534f81f7cad7aa7e70074de0a", "c2450380728a67357432e702b07ac2d26931673dbeec0fd5684976a0036d13ec"),
            canvasstr.referencedEventIds(),
        )
        assertEquals(listOf("33401:$vinney:tag-some-podcasters-334069", contribution), canvasstr.linkedAddressIds())
        assertTrue(canvasstr.addressHints().any { it.addressId == contribution })
        assertEquals(3, canvasstr.linkedEventIds().size)

        val gleaner = assertIs<CatallaxTaskConclusionEvent>(Event.fromJson(gleanerConclusion))
        assertEquals("0037e89163dd4d1c81b1542d7726439202f81c88c12f874a699b7ff816cca7de", gleaner.patron()?.pubKey)
        assertEquals(gleaner.pubKey, gleaner.arbiter()?.pubKey)
        assertEquals("b83a28b7e4e5d20bd960c5faeb6625f95529166b8bdb045d42634a2f35919450", gleaner.worker()?.pubKey)

        val final = assertIs<CatallaxTaskConclusionEvent>(Event.fromJson(campaignFinal))
        assertEquals(CatallaxResolution.CANCELLED, final.resolution())
        assertTrue(final.isCampaignFinal())
    }

    @Test
    fun otherKind3402ShapesStayUnrecognized() {
        assertIs<UnrecognizedKind3402Event>(Event.fromJson(wotPay))
        assertIs<UnrecognizedKind3402Event>(Event.fromJson(emptyProbe))
        // A kind-level probe answers with the conclusion.
        assertTrue(EventFactory.isKnownKind(CatallaxTaskConclusionEvent.KIND))
        assertIs<CatallaxTaskConclusionEvent>(EventFactory.probe(CatallaxTaskConclusionEvent.KIND))
    }

    @Test
    fun buildersParseBack() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val signedArbiter =
                signer.sign(
                    CatallaxArbiterEvent.build(
                        arbiter = PTag(signer.pubKey),
                        name = "Fair judge",
                        feeType = CatallaxFeeType.PERCENTAGE,
                        feeAmount = "0.02",
                        about = "I read the work",
                        minAmountInSats = 1000,
                        maxAmountInSats = 1000000,
                        topics = listOf("docs"),
                        dTag = "judge",
                    ),
                )
            val arbiter = assertIs<CatallaxArbiterEvent>(EventFactory.create<Event>(signedArbiter.id, signedArbiter.pubKey, signedArbiter.createdAt, signedArbiter.kind, signedArbiter.tags, signedArbiter.content, signedArbiter.sig))
            assertEquals(CatallaxArbiterContent("Fair judge", "I read the work", null, null), arbiter.arbiterContent())
            assertEquals(0.02, arbiter.feeFraction())
            assertEquals(1000L, arbiter.minAmountInSats())
            assertEquals(1000000L, arbiter.maxAmountInSats())
            assertEquals(listOf("catallax", "docs"), arbiter.topics())
            assertEquals(signer.pubKey, arbiter.arbiter()?.pubKey)

            val task = ATag(CatallaxTaskEvent.KIND, vinney, "write-docs", null)
            val receipt = "e65fa10c86c2d8c514ce1c2ad02aac52b944a0f534f81f7cad7aa7e70074de0a"
            val signedConclusion =
                signer.sign(
                    CatallaxTaskConclusionEvent.build(
                        task = task,
                        resolution = CatallaxResolution.REJECTED,
                        patron = PTag(vinney),
                        arbiter = PTag(signer.pubKey),
                        details = "Missing the README",
                        payoutReceiptIds = listOf(receipt),
                    ),
                )
            val conclusion = assertIs<CatallaxTaskConclusionEvent>(EventFactory.create<Event>(signedConclusion.id, signedConclusion.pubKey, signedConclusion.createdAt, signedConclusion.kind, signedConclusion.tags, signedConclusion.content, signedConclusion.sig))
            assertEquals(CatallaxResolution.REJECTED, conclusion.resolution())
            assertEquals("Missing the README", conclusion.resolutionDetails())
            assertEquals(task.toTag(), conclusion.taskAddressId())
            assertEquals(vinney, conclusion.patron()?.pubKey)
            assertEquals(signer.pubKey, conclusion.arbiter()?.pubKey)
            assertNull(conclusion.worker())
            assertEquals(listOf(receipt), conclusion.referencedEventIds())
        }
}
