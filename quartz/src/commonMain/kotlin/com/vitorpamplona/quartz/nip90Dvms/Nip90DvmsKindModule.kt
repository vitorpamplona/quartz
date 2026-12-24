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
package com.vitorpamplona.quartz.nip90Dvms

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryRequest.DvmContentDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.contentSearch.DvmContentSearchRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.contentSearch.DvmContentSearchResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.dvmHeartbeat.DvmHeartbeatEvent
import com.vitorpamplona.quartz.nip90Dvms.eventCount.DvmEventCountRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.eventCount.DvmEventCountResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.eventPowDelegation.DvmEventPowDelegationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.eventPowDelegation.DvmEventPowDelegationResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.eventPublishSchedule.DvmEventPublishScheduleRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.eventPublishSchedule.DvmEventPublishScheduleResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.eventTimestamping.DvmEventTimestampingRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.eventTimestamping.DvmEventTimestampingResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.imageGeneration.DvmImageGenerationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.imageGeneration.DvmImageGenerationResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.imageToVideo.DvmImageToVideoRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.imageToVideo.DvmImageToVideoResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.malwareScanning.DvmMalwareScanRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.malwareScanning.DvmMalwareScanResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.opReturn.DvmOpReturnRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.opReturn.DvmOpReturnResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.peopleSearch.DvmPeopleSearchRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.peopleSearch.DvmPeopleSearchResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.status.DvmStatusEvent
import com.vitorpamplona.quartz.nip90Dvms.summarization.DvmSummarizationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.summarization.DvmSummarizationResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.textExtraction.DvmTextExtractionRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.textExtraction.DvmTextExtractionResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.textGeneration.DvmTextGenerationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.textGeneration.DvmTextGenerationResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.textToSpeech.DvmTextToSpeechRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.textToSpeech.DvmTextToSpeechResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.translation.DvmTranslationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.translation.DvmTranslationResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.userDiscoveryRequest.DvmUserDiscoveryRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.userDiscoveryResponse.DvmUserDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.videoConversion.DvmVideoConversionRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.videoConversion.DvmVideoConversionResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.videoTranslation.DvmVideoTranslationRequestEvent
import com.vitorpamplona.quartz.nip90Dvms.videoTranslation.DvmVideoTranslationResponseEvent

/**
 * The event kinds of `com.vitorpamplona.quartz.nip90Dvms` for `KindRegistry`: `DvmStatusEvent`
 * (7000), `DvmHeartbeatEvent` (11998), `DvmTextExtractionRequestEvent` (5000),
 * `DvmTextExtractionResponseEvent` (6000), `DvmSummarizationRequestEvent` (5001),
 * `DvmSummarizationResponseEvent` (6001), `DvmTranslationRequestEvent` (5002),
 * `DvmTranslationResponseEvent` (6002), `DvmTextGenerationRequestEvent` (5050),
 * `DvmTextGenerationResponseEvent` (6050), `DvmImageGenerationRequestEvent` (5100),
 * `DvmImageGenerationResponseEvent` (6100), `DvmVideoConversionRequestEvent` (5200),
 * `DvmVideoConversionResponseEvent` (6200), `DvmVideoTranslationRequestEvent` (5201),
 * `DvmVideoTranslationResponseEvent` (6201), `DvmImageToVideoRequestEvent` (5202),
 * `DvmImageToVideoResponseEvent` (6202), `DvmTextToSpeechRequestEvent` (5250),
 * `DvmTextToSpeechResponseEvent` (6250), `DvmContentDiscoveryRequestEvent` (5300),
 * `DvmContentDiscoveryResponseEvent` (6300), `DvmUserDiscoveryRequestEvent` (5301),
 * `DvmUserDiscoveryResponseEvent` (6301), `DvmContentSearchRequestEvent` (5302),
 * `DvmContentSearchResponseEvent` (6302), `DvmPeopleSearchRequestEvent` (5303),
 * `DvmPeopleSearchResponseEvent` (6303), `DvmEventCountRequestEvent` (5400),
 * `DvmEventCountResponseEvent` (6400), `DvmMalwareScanRequestEvent` (5500),
 * `DvmMalwareScanResponseEvent` (6500), `DvmEventTimestampingRequestEvent` (5900),
 * `DvmEventTimestampingResponseEvent` (6900), `DvmOpReturnRequestEvent` (5901),
 * `DvmOpReturnResponseEvent` (6901), `DvmEventPublishScheduleRequestEvent` (5905),
 * `DvmEventPublishScheduleResponseEvent` (6905), `DvmEventPowDelegationRequestEvent` (5970),
 * `DvmEventPowDelegationResponseEvent` (6970).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip90DvmsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(DvmStatusEvent.KIND, DvmHeartbeatEvent.KIND, DvmTextExtractionRequestEvent.KIND, DvmTextExtractionResponseEvent.KIND, DvmSummarizationRequestEvent.KIND, DvmSummarizationResponseEvent.KIND, DvmTranslationRequestEvent.KIND, DvmTranslationResponseEvent.KIND, DvmTextGenerationRequestEvent.KIND, DvmTextGenerationResponseEvent.KIND, DvmImageGenerationRequestEvent.KIND, DvmImageGenerationResponseEvent.KIND, DvmVideoConversionRequestEvent.KIND, DvmVideoConversionResponseEvent.KIND, DvmVideoTranslationRequestEvent.KIND, DvmVideoTranslationResponseEvent.KIND, DvmImageToVideoRequestEvent.KIND, DvmImageToVideoResponseEvent.KIND, DvmTextToSpeechRequestEvent.KIND, DvmTextToSpeechResponseEvent.KIND, DvmContentDiscoveryRequestEvent.KIND, DvmContentDiscoveryResponseEvent.KIND, DvmUserDiscoveryRequestEvent.KIND, DvmUserDiscoveryResponseEvent.KIND, DvmContentSearchRequestEvent.KIND, DvmContentSearchResponseEvent.KIND, DvmPeopleSearchRequestEvent.KIND, DvmPeopleSearchResponseEvent.KIND, DvmEventCountRequestEvent.KIND, DvmEventCountResponseEvent.KIND, DvmMalwareScanRequestEvent.KIND, DvmMalwareScanResponseEvent.KIND, DvmEventTimestampingRequestEvent.KIND, DvmEventTimestampingResponseEvent.KIND, DvmOpReturnRequestEvent.KIND, DvmOpReturnResponseEvent.KIND, DvmEventPublishScheduleRequestEvent.KIND, DvmEventPublishScheduleResponseEvent.KIND, DvmEventPowDelegationRequestEvent.KIND, DvmEventPowDelegationResponseEvent.KIND)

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
            DvmStatusEvent.KIND -> {
                DvmStatusEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmHeartbeatEvent.KIND -> {
                DvmHeartbeatEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextExtractionRequestEvent.KIND -> {
                DvmTextExtractionRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextExtractionResponseEvent.KIND -> {
                DvmTextExtractionResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmSummarizationRequestEvent.KIND -> {
                DvmSummarizationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmSummarizationResponseEvent.KIND -> {
                DvmSummarizationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTranslationRequestEvent.KIND -> {
                DvmTranslationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTranslationResponseEvent.KIND -> {
                DvmTranslationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextGenerationRequestEvent.KIND -> {
                DvmTextGenerationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextGenerationResponseEvent.KIND -> {
                DvmTextGenerationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmImageGenerationRequestEvent.KIND -> {
                DvmImageGenerationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmImageGenerationResponseEvent.KIND -> {
                DvmImageGenerationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmVideoConversionRequestEvent.KIND -> {
                DvmVideoConversionRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmVideoConversionResponseEvent.KIND -> {
                DvmVideoConversionResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmVideoTranslationRequestEvent.KIND -> {
                DvmVideoTranslationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmVideoTranslationResponseEvent.KIND -> {
                DvmVideoTranslationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmImageToVideoRequestEvent.KIND -> {
                DvmImageToVideoRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmImageToVideoResponseEvent.KIND -> {
                DvmImageToVideoResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextToSpeechRequestEvent.KIND -> {
                DvmTextToSpeechRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmTextToSpeechResponseEvent.KIND -> {
                DvmTextToSpeechResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmContentDiscoveryRequestEvent.KIND -> {
                DvmContentDiscoveryRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmContentDiscoveryResponseEvent.KIND -> {
                DvmContentDiscoveryResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmUserDiscoveryRequestEvent.KIND -> {
                DvmUserDiscoveryRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmUserDiscoveryResponseEvent.KIND -> {
                DvmUserDiscoveryResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmContentSearchRequestEvent.KIND -> {
                DvmContentSearchRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmContentSearchResponseEvent.KIND -> {
                DvmContentSearchResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmPeopleSearchRequestEvent.KIND -> {
                DvmPeopleSearchRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmPeopleSearchResponseEvent.KIND -> {
                DvmPeopleSearchResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventCountRequestEvent.KIND -> {
                DvmEventCountRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventCountResponseEvent.KIND -> {
                DvmEventCountResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmMalwareScanRequestEvent.KIND -> {
                DvmMalwareScanRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmMalwareScanResponseEvent.KIND -> {
                DvmMalwareScanResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventTimestampingRequestEvent.KIND -> {
                DvmEventTimestampingRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventTimestampingResponseEvent.KIND -> {
                DvmEventTimestampingResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmOpReturnRequestEvent.KIND -> {
                DvmOpReturnRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmOpReturnResponseEvent.KIND -> {
                DvmOpReturnResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventPublishScheduleRequestEvent.KIND -> {
                DvmEventPublishScheduleRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventPublishScheduleResponseEvent.KIND -> {
                DvmEventPublishScheduleResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventPowDelegationRequestEvent.KIND -> {
                DvmEventPowDelegationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DvmEventPowDelegationResponseEvent.KIND -> {
                DvmEventPowDelegationResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                DvmStatusEvent.KIND to KindName("DVM Status", "90"),
                DvmContentDiscoveryRequestEvent.KIND to KindName("DVM Content Req", "90"),
                DvmContentDiscoveryResponseEvent.KIND to KindName("DVM Content Resp", "90"),
                DvmUserDiscoveryRequestEvent.KIND to KindName("DVM User Req", "90"),
                DvmUserDiscoveryResponseEvent.KIND to KindName("DVM User Resp", "90"),
                DvmTextExtractionRequestEvent.KIND to KindName("DVM Text Extraction Req", "90"),
                DvmSummarizationRequestEvent.KIND to KindName("DVM Summarization Req", "90"),
                DvmTranslationRequestEvent.KIND to KindName("DVM Translation Req", "90"),
                DvmTextGenerationRequestEvent.KIND to KindName("DVM Text Generation Req", "90"),
                DvmImageGenerationRequestEvent.KIND to KindName("DVM Image Generation Req", "90"),
                DvmVideoConversionRequestEvent.KIND to KindName("DVM Video Conversion Req", "90"),
                DvmVideoTranslationRequestEvent.KIND to KindName("DVM Video Translation Req", "90"),
                DvmImageToVideoRequestEvent.KIND to KindName("DVM Image To Video Req", "90"),
                DvmTextToSpeechRequestEvent.KIND to KindName("DVM Text To Speech Req", "90"),
                DvmContentSearchRequestEvent.KIND to KindName("DVM Content Search Req", "90"),
                DvmPeopleSearchRequestEvent.KIND to KindName("DVM People Search Req", "90"),
                DvmEventCountRequestEvent.KIND to KindName("DVM Event Count Req", "90"),
                DvmMalwareScanRequestEvent.KIND to KindName("DVM Malware Scan Req", "90"),
                DvmEventTimestampingRequestEvent.KIND to KindName("DVM Timestamping Req", "90"),
                DvmOpReturnRequestEvent.KIND to KindName("DVM OpReturn Req", "90"),
                DvmEventPublishScheduleRequestEvent.KIND to KindName("DVM Publish Schedule Req", "90"),
                DvmEventPowDelegationRequestEvent.KIND to KindName("DVM PoW Delegation Req", "90"),
                DvmTextExtractionResponseEvent.KIND to KindName("DVM Text Extraction Resp", "90"),
                DvmSummarizationResponseEvent.KIND to KindName("DVM Summarization Resp", "90"),
                DvmTranslationResponseEvent.KIND to KindName("DVM Translation Resp", "90"),
                DvmTextGenerationResponseEvent.KIND to KindName("DVM Text Generation Resp", "90"),
                DvmImageGenerationResponseEvent.KIND to KindName("DVM Image Generation Resp", "90"),
                DvmVideoConversionResponseEvent.KIND to KindName("DVM Video Conversion Resp", "90"),
                DvmVideoTranslationResponseEvent.KIND to KindName("DVM Video Translation Resp", "90"),
                DvmImageToVideoResponseEvent.KIND to KindName("DVM Image To Video Resp", "90"),
                DvmTextToSpeechResponseEvent.KIND to KindName("DVM Text To Speech Resp", "90"),
                DvmContentSearchResponseEvent.KIND to KindName("DVM Content Search Resp", "90"),
                DvmPeopleSearchResponseEvent.KIND to KindName("DVM People Search Resp", "90"),
                DvmEventCountResponseEvent.KIND to KindName("DVM Event Count Resp", "90"),
                DvmMalwareScanResponseEvent.KIND to KindName("DVM Malware Scan Resp", "90"),
                DvmEventTimestampingResponseEvent.KIND to KindName("DVM Timestamping Resp", "90"),
                DvmOpReturnResponseEvent.KIND to KindName("DVM OpReturn Resp", "90"),
                DvmEventPublishScheduleResponseEvent.KIND to KindName("DVM Publish Schedule Resp", "90"),
                DvmEventPowDelegationResponseEvent.KIND to KindName("DVM PoW Delegation Resp", "90"),
                DvmHeartbeatEvent.KIND to KindName("DVM Heartbeat", "90"),
            )
}
