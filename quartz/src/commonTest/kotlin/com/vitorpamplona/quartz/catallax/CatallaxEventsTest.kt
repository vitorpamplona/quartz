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
import com.vitorpamplona.quartz.catallax.bid.CatallaxBid
import com.vitorpamplona.quartz.catallax.bid.catallaxBid
import com.vitorpamplona.quartz.catallax.bid.tags.CatallaxBidAmount
import com.vitorpamplona.quartz.catallax.conclusion.CatallaxTaskConclusionEvent
import com.vitorpamplona.quartz.catallax.conclusion.UnrecognizedKind3402Event
import com.vitorpamplona.quartz.catallax.conclusion.tags.CatallaxResolution
import com.vitorpamplona.quartz.catallax.tags.CatallaxRole
import com.vitorpamplona.quartz.catallax.tags.MarkedEventTag
import com.vitorpamplona.quartz.catallax.task.CatallaxTaskEvent
import com.vitorpamplona.quartz.catallax.task.escrowToArbiter
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTarget
import com.vitorpamplona.quartz.catallax.task.tags.CatallaxTaskStatus
import com.vitorpamplona.quartz.experimental.fitness.workout.ExerciseTemplateEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.UnrecognizedKind33401Event
import com.vitorpamplona.quartz.nip01Core.core.Address
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.hints.EventHintBundle
import com.vitorpamplona.quartz.nip01Core.signers.EventTemplate
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip01Core.tags.references.reference
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip57Zaps.splits.ZapSplitSetup
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplit
import com.vitorpamplona.quartz.nip57Zaps.splits.zapSplitSetup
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

    /** onelasttab: a game listing on kind 33401, neither a task nor an exercise template. */
    private val onelasttabGame =
        """{"id":"97def527db41dd056902216332d458e64b4894ce1b8954ac7e8c6cdf29f4fb64","pubkey":"97cc446d03d1327c6146a2fe668dc1de344af1d2baf2265158575602b990b90b","created_at":1797961373,"kind":33401,"tags":[["d","prompt-of-war"],["t","onelasttab"],["x","18ada4f0f98a82bf96e618b76494a4cf86019903e94fbef5b777c8562b5f8ef3"],["dev","HQLRW2WySHP4xn3uwwuPnrhmuxmNuGFdAcX9KzXjk5vB"],["title","Prompt of War"],["price","0","USDC"],["r","https://onelasttab.com/blobs/18ada4f0f98a82bf96e618b76494a4cf86019903e94fbef5b777c8562b5f8ef3"],["format","quick"],["t","strategy"],["t","typing"],["t","arcade"]],"content":"{\"id\":\"prompt-of-war\",\"title\":\"Prompt of War\",\"description\":\"Type anything. It gets drawn, walks out of your base and fights for you.\",\"tags\":[\"strategy\",\"typing\",\"arcade\"],\"devWallet\":\"HQLRW2WySHP4xn3uwwuPnrhmuxmNuGFdAcX9KzXjk5vB\",\"creatorName\":\"One Last Tab\",\"format\":\"quick\",\"durationMinutes\":5,\"unlockPriceUsdc\":0,\"bundleSha256\":\"18ada4f0f98a82bf96e618b76494a4cf86019903e94fbef5b777c8562b5f8ef3\",\"mirrors\":[\"https://onelasttab.com/blobs/18ada4f0f98a82bf96e618b76494a4cf86019903e94fbef5b777c8562b5f8ef3\"],\"thumbnailUrl\":\"https://onelasttab.com/blobs/c75f64a9ea93338322ead9cf12d33d655c846181c46131ae96bdc7392e01136a\",\"createdAt\":\"2026-12-22T17:42:44.586Z\",\"signature\":\"iAWMV1DaG7SM66c3hqustEaLPjMTCGuKfBEor2AKyqvB6wRv2SPEgPNT7o9Zc7yxW5fxHTdv9aGzD1b4xKzKD2w\"}","sig":"2e426c2b353062b875b882232c47a92b3b6b5edc9a51a640238dc32f0ae4da2c7244a2c81480bdeedda210c78126c535477db58a019c17a4a64cbab93c02949e"}"""

    /** rfp.land: a worker's bid, a NIP-22 comment on [rfpTask]. */
    private val rfpBid =
        """{"id":"91a9958a7f251cbb462e4ed981b05ebe09cd581ae91f63db524a732fb9f9b636","pubkey":"b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e","created_at":1793593951,"kind":1111,"tags":[["A","33401:d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f:sample-e2e-f02c0aa7",""],["K","33401"],["P","d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f"],["a","33401:d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f:sample-e2e-f02c0aa7",""],["k","33401"],["p","d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f"],["e","3902a6bb7807526331ccdfe96049fd4bd45323bc7e9bc84745a380596e7844bc"],["bid","21000","sat"],["eta","1794457951"],["client","rfp.land"],["t","rfp-bid"],["L","rfp.land"],["l","demo","rfp.land"],["t","rfp-demo"]],"content":"SAMPLE (e2e): bid from a throwaway key.","sig":"c317a10c6b998e096ad210e5e1ab4ad0df2786d2678674934268e6fc214fd44cf506d67fa562a2f63a3fbc465afbc3d188934226b9048ff4a2245845e4bf3c99"}"""

    @Test
    fun otherKind33401ShapesStayUnrecognized() {
        assertIs<UnrecognizedKind33401Event>(Event.fromJson(onelasttabGame))
        // A kind-level probe answers with the exercise template.
        assertIs<ExerciseTemplateEvent>(EventFactory.probe(CatallaxTaskEvent.KIND))
    }

    @Test
    fun readsBids() {
        val comment = assertIs<CommentEvent>(Event.fromJson(rfpBid))
        val bid = comment.catallaxBid()!!
        assertEquals(21000L, bid.amountInSats())
        assertEquals(1794457951L, bid.eta)
        assertEquals("33401:d0dcc15420b1175773edd172d4bb8c436ec03f54ef78419cb9702a1af9f8d86f:sample-e2e-f02c0aa7", comment.replyingToAddressId())
        assertNull(CatallaxBidAmount(5, "usd").inSats())
    }

    @Test
    fun bidBuilderParsesBack() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val task = assertIs<CatallaxTaskEvent>(Event.fromJson(rfpTask))
            val signed = signer.sign(CatallaxBid.build(EventHintBundle(task), "I can do it", 20000, eta = 1800000000))
            val comment = assertIs<CommentEvent>(EventFactory.create<Event>(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig))
            assertEquals(CatallaxBid(CatallaxBidAmount(20000, "sat"), 1800000000), comment.catallaxBid())
            assertEquals(task.addressTag(), comment.replyingToAddressId())
            assertEquals("I can do it", comment.content)
        }

    @Test
    fun updateAssignsAWorkerAndKeepsTheAppsTags() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            // canvasstr.org's unmarked task: patron and arbiter by position, campaign tags.
            val task = assertIs<CatallaxTaskEvent>(Event.fromJson(twoTargets))
            val worker = "b4383d3e8ffa08eea3ac2dd3108bb326d47ab683e0df4cdf22345851a9f12b2e"
            val receipt = "e65fa10c86c2d8c514ce1c2ad02aac52b944a0f534f81f7cad7aa7e70074de0a"
            val template =
                CatallaxTaskEvent.update(
                    task,
                    status = CatallaxTaskStatus.IN_PROGRESS,
                    worker = PTag(worker),
                    addFundingReceipts = listOf(receipt, receipt),
                )
            val signed = signer.sign(template)
            val updated = assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig))
            assertEquals(task.dTag(), updated.dTag())
            assertEquals(task.taskContent(), updated.taskContent())
            assertEquals(task.patron()?.pubKey, updated.patron()?.pubKey)
            assertEquals(task.arbiter()?.pubKey, updated.arbiter()?.pubKey)
            assertEquals(worker, updated.worker()?.pubKey)
            assertEquals(CatallaxTaskStatus.IN_PROGRESS, updated.status())
            assertEquals(listOf(receipt), updated.fundingReceiptIds())
            assertEquals(task.amountInSats(), updated.amountInSats())
            assertEquals(task.targets(), updated.targets())
            assertEquals(task.rateInSats(), updated.rateInSats())
            assertEquals(1, updated.tags.count { it[0] == "status" })
            // Positional readers still see patron, arbiter, worker.
            assertEquals(listOf(task.patron()?.pubKey, task.arbiter()?.pubKey, worker), updated.participantKeys())

            // Unassigning drops the worker and keeps the rest.
            val signed2 = signer.sign(CatallaxTaskEvent.update(updated, status = CatallaxTaskStatus.FUNDED, worker = null))
            val unassigned = assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(signed2.id, signed2.pubKey, signed2.createdAt, signed2.kind, signed2.tags, signed2.content, signed2.sig))
            assertNull(unassigned.worker())
            assertEquals(listOf(receipt), unassigned.fundingReceiptIds())
        }

    @Test
    fun zapsFundTheEscrowWhenTheyGoToTheArbiter() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val withSplit = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney)) { escrowToArbiter(PTag(vinney)) })
            assertTrue(assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(withSplit.id, withSplit.pubKey, withSplit.createdAt, withSplit.kind, withSplit.tags, withSplit.content, withSplit.sig)).zapsFundEscrow())
            val noSplit = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney)))
            assertFalse(assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(noSplit.id, noSplit.pubKey, noSplit.createdAt, noSplit.kind, noSplit.tags, noSplit.content, noSplit.sig)).zapsFundEscrow())
            // canvasstr.org: the patron is its own arbiter, so zaps to the author fund it.
            assertTrue(assertIs<CatallaxTaskEvent>(Event.fromJson(twoTargets)).zapsFundEscrow())
        }

    @Test
    fun updateMovesTheTaskToANewArbiter() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val newArbiter = "07f08f055f93d1e0c1d92b6124b21a84009bace125e9ce03559cfa0d200264b0"
            val service = ATag(CatallaxArbiterEvent.KIND, newArbiter, "default", null)
            val first = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney), topics = listOf("docs")) { escrowToArbiter(PTag(vinney)) })
            val task = assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(first.id, first.pubKey, first.createdAt, first.kind, first.tags, first.content, first.sig))
            val next = signer.sign(CatallaxTaskEvent.update(task, arbiter = PTag(newArbiter), arbiterService = service, topics = listOf("writing")))
            val moved = assertIs<CatallaxTaskEvent>(EventFactory.create<Event>(next.id, next.pubKey, next.createdAt, next.kind, next.tags, next.content, next.sig))
            assertEquals(newArbiter, moved.arbiter()?.pubKey)
            assertEquals(service.toTag(), moved.arbiterServiceAddressId())
            assertTrue(moved.zapsFundEscrow())
            assertEquals(1, moved.tags.count { it[0] == "zap" })
            assertEquals(listOf("catallax", "writing"), moved.topics())
            assertEquals(listOf(signer.pubKey, newArbiter), moved.participantKeys())
        }

    @Test
    fun updateReplacesTheLinkAndKeepsOtherReferences() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val task = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, url = "https://a.example/") { reference("https://other.example/") })
            val kept = signer.sign(CatallaxTaskEvent.update(task, title = "Docs 2"))
            assertEquals("https://a.example/", kept.url())
            assertEquals(2, kept.tags.count { it[0] == "r" })

            val moved = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, url = "https://b.example/"))))
            assertEquals(listOf("https://b.example/", "https://other.example/"), moved.tags.filter { it[0] == "r" }.map { it[1] })
            assertEquals("https://b.example/", moved.url())

            // No link left means no other `r` reads as one.
            val cleared = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, url = null))))
            assertNull(cleared.url())
        }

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

    @Test
    fun conclusionCitesThePayoutBeforeTheTaskAsTheDraftOrdersThem() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val receipt = "e65fa10c86c2d8c514ce1c2ad02aac52b944a0f534f81f7cad7aa7e70074de0a"
            val version = "56eb9a1d3d3b23a2a2c5fc42720eeb049637ab10dfe66999c4efd913a7b94665"
            val signed =
                signer.sign(
                    CatallaxTaskConclusionEvent.build(
                        task = ATag(CatallaxTaskEvent.KIND, vinney, "write-docs", null),
                        resolution = CatallaxResolution.SUCCESSFUL,
                        patron = PTag(vinney),
                        arbiter = PTag(signer.pubKey),
                        payoutReceiptIds = listOf(receipt),
                        taskVersionId = version,
                    ),
                )
            // The reference client reads eTags[0] as the payout and eTags[1] as the task.
            assertEquals(listOf(receipt, version), signed.tags.filter { it[0] == "e" }.map { it[1] })
        }

    @Test
    fun aWorkerOnATaskWithoutAnArbiterIsNotReadAsTheArbiter() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val worker = KeyPair().pubKey.toHexKey()
            val task = patron.sign(CatallaxTaskEvent.build(PTag(patron.pubKey), "Docs", 1000))
            val assigned = patron.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.IN_PROGRESS, worker = PTag(worker)))
            // Positional readers see patron, arbiter (the patron judges it), worker.
            assertEquals(listOf(patron.pubKey, patron.pubKey, worker), assigned.participantKeys())
            assertEquals(patron.pubKey, assigned.arbiter()?.pubKey)
            assertEquals(worker, assigned.worker()?.pubKey)
        }

    @Test
    fun theArbiterAndTheWorkerMoveTheTaskUnderThePatronsAddress() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val arbiter = NostrSignerInternal(KeyPair())
            val worker = NostrSignerInternal(KeyPair())
            val stranger = NostrSignerInternal(KeyPair())

            val proposed = patron.sign(CatallaxTaskEvent.build(PTag(patron.pubKey), "Docs", 1000, arbiter = PTag(arbiter.pubKey), dTag = "docs", createdAt = 100))
            val assigned = patron.sign(CatallaxTaskEvent.update(proposed, status = CatallaxTaskStatus.IN_PROGRESS, worker = PTag(worker.pubKey), createdAt = 200))
            val submitted = worker.sign(CatallaxTaskEvent.update(assigned, status = CatallaxTaskStatus.SUBMITTED, createdAt = 300))
            assertEquals(assigned.patronAddress(), submitted.patronAddress())
            assertFalse(submitted.isPatronsVersion())

            // The patron's own copy is where the roles come from; the worker's newer one counts.
            assertEquals(submitted, CatallaxTaskEvent.latestAuthorized(proposed.patronAddress(), listOf(submitted, assigned)))
            assertNull(CatallaxTaskEvent.latestAuthorized(proposed.patronAddress(), listOf(submitted)))

            // A stranger's copy, or a worker's that hands the task to someone else, does not.
            val hijack = stranger.sign(CatallaxTaskEvent.update(assigned, status = CatallaxTaskStatus.CONCLUDED, createdAt = 400))
            val handOff = worker.sign(CatallaxTaskEvent.update(assigned, worker = PTag(stranger.pubKey), createdAt = 400))
            assertEquals(submitted, CatallaxTaskEvent.latestAuthorized(proposed.patronAddress(), listOf(assigned, submitted, hijack, handOff)))

            // The arbiter can take the worker off; it cannot swap itself out.
            val removed = arbiter.sign(CatallaxTaskEvent.update(submitted, status = CatallaxTaskStatus.FUNDED, worker = null, createdAt = 500))
            val swapped = arbiter.sign(CatallaxTaskEvent.update(submitted, arbiter = PTag(stranger.pubKey), createdAt = 500))
            assertTrue(CatallaxTaskEvent.canUpdate(submitted, removed))
            assertFalse(CatallaxTaskEvent.canUpdate(submitted, swapped))
            assertEquals(removed, CatallaxTaskEvent.latestAuthorized(proposed.patronAddress(), listOf(assigned, submitted, removed)))
        }

    @Test
    fun crowdfundGoalSendsZapsToTheArbiter() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val goal = patron.sign(CatallaxTaskEvent.crowdfundGoal(Address(CatallaxTaskEvent.KIND, patron.pubKey, "docs"), "Docs", 21000, PTag(vinney), emptyList()))
            assertEquals(21_000_000L, goal.amount())
            assertEquals("${CatallaxTaskEvent.KIND}:${patron.pubKey}:docs", goal.tags.first { it[0] == "a" }[1])
            assertEquals(listOf(vinney), goal.tags.filter { it[0] == "zap" }.map { it[1] })
        }

    @Test
    fun feeOnATask() {
        val percent = assertIs<CatallaxArbiterEvent>(Event.fromJson(grantlessArbiter))
        assertEquals(10_000L, percent.feeInSats(100_000))
        assertEquals(0L, percent.feeInSats(0))
    }

    private fun reparse(signed: Event): Event = EventFactory.create(signed.id, signed.pubKey, signed.createdAt, signed.kind, signed.tags, signed.content, signed.sig)

    @Test
    fun onlyThePatronChangesTheTermsOfATask() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val arbiter = NostrSignerInternal(KeyPair())
            val worker = NostrSignerInternal(KeyPair())
            val stranger = KeyPair().pubKey.toHexKey()
            val proposed =
                patron.sign(
                    CatallaxTaskEvent.build(PTag(patron.pubKey), "Docs", 1000, arbiter = PTag(arbiter.pubKey), dTag = "docs", createdAt = 100) { escrowToArbiter(PTag(arbiter.pubKey)) },
                )
            val assigned = patron.sign(CatallaxTaskEvent.update(proposed, status = CatallaxTaskStatus.IN_PROGRESS, worker = PTag(worker.pubKey), createdAt = 200))

            // The worker can't send the escrow's zaps to itself, raise the amount or conclude the task.
            val redirect =
                worker.sign(
                    CatallaxTaskEvent.update(assigned, createdAt = 300) {
                        remove("zap")
                        escrowToArbiter(PTag(worker.pubKey))
                    },
                )
            val raise = worker.sign(CatallaxTaskEvent.update(assigned, amountInSats = 5000, createdAt = 300))
            val close = worker.sign(CatallaxTaskEvent.update(assigned, status = CatallaxTaskStatus.CONCLUDED, createdAt = 300))
            val retitle = worker.sign(CatallaxTaskEvent.update(assigned, title = "Mine now", status = CatallaxTaskStatus.SUBMITTED, createdAt = 300))
            listOf(redirect, raise, close, retitle).forEach { assertFalse(CatallaxTaskEvent.canUpdate(assigned, it)) }
            assertTrue(CatallaxTaskEvent.canUpdate(assigned, worker.sign(CatallaxTaskEvent.update(assigned, status = CatallaxTaskStatus.SUBMITTED, createdAt = 300))))

            // Another app that writes no zap split may still move it (grantless.org drops it).
            val dropped = arbiter.sign(CatallaxTaskEvent.update(assigned, status = CatallaxTaskStatus.FUNDED, worker = null, createdAt = 300) { remove("zap") })
            assertTrue(CatallaxTaskEvent.canUpdate(assigned, dropped))

            // The arbiter takes the worker off, but can't give the task to someone else.
            val reassign = arbiter.sign(CatallaxTaskEvent.update(assigned, worker = PTag(stranger), createdAt = 300))
            assertFalse(CatallaxTaskEvent.canUpdate(assigned, reassign))
            val assignFromNone = arbiter.sign(CatallaxTaskEvent.update(proposed, status = CatallaxTaskStatus.IN_PROGRESS, worker = PTag(stranger), createdAt = 300))
            assertFalse(CatallaxTaskEvent.canUpdate(proposed, assignFromNone))
            assertEquals(assigned, CatallaxTaskEvent.latestAuthorized(proposed.patronAddress(), listOf(proposed, assigned, redirect, raise, close, reassign)))
        }

    @Test
    fun aStrangersBackdatedCopyIsNotTheTask() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val stranger = NostrSignerInternal(KeyPair())
            val real = patron.sign(CatallaxTaskEvent.build(PTag(patron.pubKey), "Docs", 1000, dTag = "docs", createdAt = 100))
            // No `p`: its patron reads as its own signer.
            val fake = stranger.sign(CatallaxTaskEvent.build(PTag(stranger.pubKey), "Docs", 9000, dTag = "docs", createdAt = 1) { remove("p") })
            val later = patron.sign(CatallaxTaskEvent.update(real, status = CatallaxTaskStatus.FUNDED, createdAt = 200))
            assertEquals(later, CatallaxTaskEvent.latestAuthorized(real.patronAddress(), listOf(fake, real, later)))
        }

    @Test
    fun aNewArbiterDoesNotInheritTheOldService() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val service = ATag(CatallaxArbiterEvent.KIND, vinney, "svc", null)
            val task = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney), arbiterService = service))
            val other = KeyPair().pubKey.toHexKey()
            assertNull(signer.sign(CatallaxTaskEvent.update(task, arbiter = PTag(other))).let { assertIs<CatallaxTaskEvent>(reparse(it)) }.arbiterService())
            assertEquals(service.toTag(), assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.FUNDED)))).arbiterServiceAddressId())
        }

    @Test
    fun anUpdateKeepsTheZapSplitWeights() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val platform = KeyPair().pubKey.toHexKey()
            val task =
                signer.sign(
                    CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney)) {
                        zapSplit(ZapSplitSetup(vinney, null, 9.0))
                        zapSplit(ZapSplitSetup(platform, null, 1.0))
                    },
                )
            val parsed = assertIs<CatallaxTaskEvent>(reparse(task))
            val moved = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(parsed, status = CatallaxTaskStatus.IN_PROGRESS))))
            assertEquals(parsed.zapSplitSetup().toSet(), moved.zapSplitSetup().toSet())

            // A new arbiter takes over the old one's share.
            val other = KeyPair().pubKey.toHexKey()
            val handedOver = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(parsed, arbiter = PTag(other)))))
            assertEquals(setOf(ZapSplitSetup(other, null, 9.0), ZapSplitSetup(platform, null, 1.0)), handedOver.zapSplitSetup().toSet())
        }

    @Test
    fun mentionsNeverFillAnEmptyRoleSlot() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val mention = KeyPair().pubKey.toHexKey()
            val task = signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000, arbiter = PTag(vinney)) { add(arrayOf("p", mention)) })
            val moved = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.FUNDED))))
            assertEquals(listOf(signer.pubKey, vinney), moved.participantKeys())
            assertNull(moved.worker())
        }

    @Test
    fun aTaskWithoutAPatronTagKeepsItsPatronFirst() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val worker = KeyPair().pubKey.toHexKey()
            val task = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "Docs", 1000) { remove("p") })))
            val assigned = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.IN_PROGRESS, worker = PTag(worker)))))
            assertEquals(listOf(signer.pubKey, signer.pubKey, worker), assigned.participantKeys())
        }

    @Test
    fun anUpdateKeepsTheContentItDoesNotChange() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            val raw = """{"title":"X","deadline":"1794803549","budget_note":"half up front"}"""
            val task = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "X", 1000).let { EventTemplate<CatallaxTaskEvent>(it.createdAt, it.kind, it.tags, raw) })))
            val moved = signer.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.FUNDED))
            assertEquals(raw, moved.content)

            val retitled = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.update(task, title = "Y"))))
            assertEquals("Y", retitled.title())
            assertTrue(retitled.content.contains("budget_note"))
            assertTrue(retitled.content.contains("\"deadline\":\"1794803549\""))

            val plain = assertIs<CatallaxTaskEvent>(reparse(signer.sign(CatallaxTaskEvent.build(PTag(signer.pubKey), "X", 1000).let { EventTemplate<CatallaxTaskEvent>(it.createdAt, it.kind, it.tags, "Just text") })))
            assertEquals("Just text", signer.sign(CatallaxTaskEvent.update(plain, status = CatallaxTaskStatus.FUNDED)).content)
        }

    @Test
    fun aBidOnTheArbitersCopyPointsAtThePatronsTask() =
        runTest {
            val patron = NostrSignerInternal(KeyPair())
            val arbiter = NostrSignerInternal(KeyPair())
            val bidder = NostrSignerInternal(KeyPair())
            val task = patron.sign(CatallaxTaskEvent.build(PTag(patron.pubKey), "Docs", 1000, arbiter = PTag(arbiter.pubKey), dTag = "docs"))
            val funded = arbiter.sign(CatallaxTaskEvent.update(task, status = CatallaxTaskStatus.FUNDED))
            val bid = assertIs<CommentEvent>(reparse(bidder.sign(CatallaxBid.build(EventHintBundle(funded), "Me", 900))))
            assertEquals(task.addressTag(), bid.replyingToAddressId())
            assertEquals(listOf(task.addressTag()), bid.tags.filter { it[0] == "A" }.map { it[1] })
            assertEquals(listOf(patron.pubKey), bid.tags.filter { it[0] == "P" }.map { it[1] })
        }

    @Test
    fun anExerciseTemplateWithoutUnitsIsStillOne() =
        runTest {
            val signer = NostrSignerInternal(KeyPair())
            assertIs<ExerciseTemplateEvent>(reparse(signer.sign(ExerciseTemplateEvent.build("Plank", "Hold it", emptyList(), emptyList()))))
        }
}
