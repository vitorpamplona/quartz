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
package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.experimental.agora.FundraiserEvent
import com.vitorpamplona.quartz.experimental.attestations.attestation.AttestationEvent
import com.vitorpamplona.quartz.experimental.attestations.proficiency.AttestorProficiencyEvent
import com.vitorpamplona.quartz.experimental.attestations.recommendation.AttestorRecommendationEvent
import com.vitorpamplona.quartz.experimental.attestations.request.AttestationRequestEvent
import com.vitorpamplona.quartz.experimental.audio.header.AudioHeaderEvent
import com.vitorpamplona.quartz.experimental.audio.track.AudioTrackEvent
import com.vitorpamplona.quartz.experimental.ballots.BallotEvent
import com.vitorpamplona.quartz.experimental.birdstar.BirdDetectionEvent
import com.vitorpamplona.quartz.experimental.birdstar.BirdexEvent
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashChatEvent
import com.vitorpamplona.quartz.experimental.bitchat.geohash.GeohashPresenceEvent
import com.vitorpamplona.quartz.experimental.citations.CitationEvent
import com.vitorpamplona.quartz.experimental.citations.ExternalCitationEvent
import com.vitorpamplona.quartz.experimental.citations.HardcopyCitationEvent
import com.vitorpamplona.quartz.experimental.citations.PromptCitationEvent
import com.vitorpamplona.quartz.experimental.clink.debits.DebitEvent
import com.vitorpamplona.quartz.experimental.clink.debits.DebitRequest
import com.vitorpamplona.quartz.experimental.clink.debits.DebitResponse
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.DebitRequestKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.DebitResponseKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.ManageRequestKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.ManageResponseKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.OfferReceiptKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.OfferRequestKSerializer
import com.vitorpamplona.quartz.experimental.clink.kotlinSerialization.OfferResponseKSerializer
import com.vitorpamplona.quartz.experimental.clink.manage.ManageEvent
import com.vitorpamplona.quartz.experimental.clink.manage.ManageRequest
import com.vitorpamplona.quartz.experimental.clink.manage.ManageResponse
import com.vitorpamplona.quartz.experimental.clink.offers.OfferEvent
import com.vitorpamplona.quartz.experimental.clink.offers.OfferReceipt
import com.vitorpamplona.quartz.experimental.clink.offers.OfferRequest
import com.vitorpamplona.quartz.experimental.clink.offers.OfferResponse
import com.vitorpamplona.quartz.experimental.decentralizedLists.DecentralizedListEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.header.AddressableListHeaderEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.header.ListHeaderEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.item.AddressableListItemEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.item.ListItemEvent
import com.vitorpamplona.quartz.experimental.decentralizedLists.searchableListAuthoredFields
import com.vitorpamplona.quartz.experimental.decentralizedLists.searchableListDescriptions
import com.vitorpamplona.quartz.experimental.decentralizedLists.searchableListTitles
import com.vitorpamplona.quartz.experimental.decoupling.setup.EncryptionKeyListEvent
import com.vitorpamplona.quartz.experimental.decoupling.transfer.request.EncryptionKeyRequestEvent
import com.vitorpamplona.quartz.experimental.decoupling.transfer.response.EncryptionKeyTransferEvent
import com.vitorpamplona.quartz.experimental.edits.TextNoteModificationEvent
import com.vitorpamplona.quartz.experimental.ephemChat.chat.EphemeralChatEvent
import com.vitorpamplona.quartz.experimental.ephemChat.list.EphemeralChatListEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.ExerciseTemplateEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutRecordEvent
import com.vitorpamplona.quartz.experimental.fitness.workout.WorkoutTemplateEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryBaseEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryPrologueEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStoryReadingStateEvent
import com.vitorpamplona.quartz.experimental.interactiveStories.InteractiveStorySceneEvent
import com.vitorpamplona.quartz.experimental.kanban.board.KanbanBoardEvent
import com.vitorpamplona.quartz.experimental.kanban.board.UnrecognizedKind30301Event
import com.vitorpamplona.quartz.experimental.kanban.card.KanbanCardEvent
import com.vitorpamplona.quartz.experimental.kanban.card.UnrecognizedKind30302Event
import com.vitorpamplona.quartz.experimental.library.BlossomPieceIndexEvent
import com.vitorpamplona.quartz.experimental.library.BookshelfDirectoryEvent
import com.vitorpamplona.quartz.experimental.library.LearningResourceEvent
import com.vitorpamplona.quartz.experimental.medical.FhirResourceEvent
import com.vitorpamplona.quartz.experimental.music.playlist.MusicPlaylistEvent
import com.vitorpamplona.quartz.experimental.music.track.MusicTrackEvent
import com.vitorpamplona.quartz.experimental.nests.admin.AdminCommandEvent
import com.vitorpamplona.quartz.experimental.nip95.data.FileStorageEvent
import com.vitorpamplona.quartz.experimental.nip95.header.FileStorageHeaderEvent
import com.vitorpamplona.quartz.experimental.nns.NNSEvent
import com.vitorpamplona.quartz.experimental.notifications.wake.WakeUpEvent
import com.vitorpamplona.quartz.experimental.postingStreak.PostingStreakEvent
import com.vitorpamplona.quartz.experimental.predictionMarkets.PredictionMarketEvent
import com.vitorpamplona.quartz.experimental.pressstr.ebook.EbookEvent
import com.vitorpamplona.quartz.experimental.pressstr.issue.MagazineIssueEvent
import com.vitorpamplona.quartz.experimental.pressstr.magazine.MagazineEvent
import com.vitorpamplona.quartz.experimental.profileGallery.ProfileGalleryEntryEvent
import com.vitorpamplona.quartz.experimental.profileTheme.active.ActiveProfileThemeEvent
import com.vitorpamplona.quartz.experimental.profileTheme.definition.ThemeDefinitionEvent
import com.vitorpamplona.quartz.experimental.ps1saves.Ps1SaveEvent
import com.vitorpamplona.quartz.experimental.publications.PublicationContentEvent
import com.vitorpamplona.quartz.experimental.publications.PublicationIndexEvent
import com.vitorpamplona.quartz.experimental.ratings.EntityRatingEvent
import com.vitorpamplona.quartz.experimental.ratings.RelayReviewEvent
import com.vitorpamplona.quartz.experimental.roadstr.confirmation.RoadEventConfirmationEvent
import com.vitorpamplona.quartz.experimental.roadstr.report.RoadEventReportEvent
import com.vitorpamplona.quartz.experimental.topEight.TopEightEvent
import com.vitorpamplona.quartz.experimental.trustedLists.TrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.addressables.AddressableTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.addressables.tags.AddressMemberTag
import com.vitorpamplona.quartz.experimental.trustedLists.events.EventTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.events.tags.EventMemberTag
import com.vitorpamplona.quartz.experimental.trustedLists.externalIds.ExternalIdTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.tags.MemberTagFields
import com.vitorpamplona.quartz.experimental.trustedLists.users.UserTrustedListEvent
import com.vitorpamplona.quartz.experimental.trustedLists.users.tags.PubKeyMemberTag
import com.vitorpamplona.quartz.experimental.videoCollaboration.VideoCollaborationEvent
import com.vitorpamplona.quartz.experimental.walletScrutiny.assetBundle.AssetBundleEvent
import com.vitorpamplona.quartz.experimental.walletScrutiny.verification.BuildVerificationEvent
import com.vitorpamplona.quartz.experimental.zapPolls.ZapPollEvent
import com.vitorpamplona.quartz.experimental.zapstore.identityProof.IdentityProofEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip87Ecash.recommendation.MintRecommendationEvent

/**
 * The kinds of the experimental kinds. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class ExperimentalKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            AttestationEvent.KIND,
            AttestationRequestEvent.KIND,
            AttestorRecommendationEvent.KIND,
            AttestorProficiencyEvent.KIND,
            AudioHeaderEvent.KIND,
            AudioTrackEvent.KIND,
            BirdDetectionEvent.KIND,
            BirdexEvent.KIND,
            EncryptionKeyRequestEvent.KIND,
            EncryptionKeyTransferEvent.KIND,
            EbookEvent.KIND,
            MagazineEvent.KIND,
            MagazineIssueEvent.KIND,
            EphemeralChatEvent.KIND,
            EphemeralChatListEvent.KIND,
            ProfileGalleryEntryEvent.KIND,
            FileStorageEvent.KIND,
            FileStorageHeaderEvent.KIND,
            FhirResourceEvent.KIND,
            FundraiserEvent.KIND,
            GeohashChatEvent.KIND,
            InteractiveStoryPrologueEvent.KIND,
            InteractiveStorySceneEvent.KIND,
            InteractiveStoryReadingStateEvent.KIND,
            OfferEvent.KIND,
            DebitEvent.KIND,
            ManageEvent.KIND,
            AdminCommandEvent.KIND,
            MusicPlaylistEvent.KIND,
            MusicTrackEvent.KIND,
            NNSEvent.KIND,
            KanbanBoardEvent.KIND,
            KanbanCardEvent.KIND,
            ZapPollEvent.KIND,
            Ps1SaveEvent.KIND,
            PostingStreakEvent.KIND,
            ActiveProfileThemeEvent.KIND,
            ThemeDefinitionEvent.KIND,
            EncryptionKeyListEvent.KIND,
            ExternalCitationEvent.KIND,
            HardcopyCitationEvent.KIND,
            PromptCitationEvent.KIND,
            LearningResourceEvent.KIND,
            BookshelfDirectoryEvent.KIND,
            BlossomPieceIndexEvent.KIND,
            EntityRatingEvent.KIND,
            PublicationIndexEvent.KIND,
            PublicationContentEvent.KIND,
            RelayReviewEvent.KIND,
            UserTrustedListEvent.KIND,
            EventTrustedListEvent.KIND,
            AddressableTrustedListEvent.KIND,
            ExternalIdTrustedListEvent.KIND,
            ListHeaderEvent.KIND,
            AddressableListHeaderEvent.KIND,
            ListItemEvent.KIND,
            AddressableListItemEvent.KIND,
            RoadEventConfirmationEvent.KIND,
            RoadEventReportEvent.KIND,
            IdentityProofEvent.KIND,
            AssetBundleEvent.KIND,
            TextNoteModificationEvent.KIND,
            TopEightEvent.KIND,
            VideoCollaborationEvent.KIND,
            WakeUpEvent.KIND,
            WorkoutRecordEvent.KIND,
            ExerciseTemplateEvent.KIND,
            WorkoutTemplateEvent.KIND,
        )

    override val claims: IntArray =
        intArrayOf(
            GeohashPresenceEvent.KIND,
            MintRecommendationEvent.KIND,
        )

    override fun claimOrder(kind: Int): Int =
        when (kind) {
            MintRecommendationEvent.KIND -> 1
            else -> 0
        }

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
            AttestationEvent.KIND -> {
                AttestationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestationRequestEvent.KIND -> {
                AttestationRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestorRecommendationEvent.KIND -> {
                AttestorRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AttestorProficiencyEvent.KIND -> {
                AttestorProficiencyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AudioHeaderEvent.KIND -> {
                AudioHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AudioTrackEvent.KIND -> {
                AudioTrackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BirdDetectionEvent.KIND -> {
                BirdDetectionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BirdexEvent.KIND -> {
                BirdexEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EncryptionKeyRequestEvent.KIND -> {
                EncryptionKeyRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EncryptionKeyTransferEvent.KIND -> {
                EncryptionKeyTransferEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EbookEvent.KIND -> {
                EbookEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MagazineEvent.KIND -> {
                MagazineEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MagazineIssueEvent.KIND -> {
                MagazineIssueEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EphemeralChatEvent.KIND -> {
                EphemeralChatEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EphemeralChatListEvent.KIND -> {
                EphemeralChatListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProfileGalleryEntryEvent.KIND -> {
                ProfileGalleryEntryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FileStorageEvent.KIND -> {
                FileStorageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FileStorageHeaderEvent.KIND -> {
                FileStorageHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FhirResourceEvent.KIND -> {
                FhirResourceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FundraiserEvent.KIND -> {
                FundraiserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeohashChatEvent.KIND -> {
                GeohashChatEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InteractiveStoryPrologueEvent.KIND -> {
                InteractiveStoryPrologueEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InteractiveStorySceneEvent.KIND -> {
                InteractiveStorySceneEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InteractiveStoryReadingStateEvent.KIND -> {
                InteractiveStoryReadingStateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            OfferEvent.KIND -> {
                OfferEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DebitEvent.KIND -> {
                DebitEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ManageEvent.KIND -> {
                ManageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AdminCommandEvent.KIND -> {
                AdminCommandEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MusicPlaylistEvent.KIND -> {
                MusicPlaylistEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MusicTrackEvent.KIND -> {
                MusicTrackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NNSEvent.KIND -> {
                NNSEvent(id, pubKey, createdAt, tags, content, sig)
            }

            KanbanBoardEvent.KIND -> {
                when {
                    BuildVerificationEvent.isBuildVerification(tags) -> BuildVerificationEvent(id, pubKey, createdAt, tags, content, sig)
                    KanbanBoardEvent.isKanbanBoard(tags) -> KanbanBoardEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> UnrecognizedKind30301Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            KanbanCardEvent.KIND -> {
                if (KanbanCardEvent.isKanbanCard(tags)) {
                    KanbanCardEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30302Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ZapPollEvent.KIND -> {
                ZapPollEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Ps1SaveEvent.KIND -> {
                Ps1SaveEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PostingStreakEvent.KIND -> {
                PostingStreakEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ActiveProfileThemeEvent.KIND -> {
                ActiveProfileThemeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ThemeDefinitionEvent.KIND -> {
                ThemeDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EncryptionKeyListEvent.KIND -> {
                EncryptionKeyListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalCitationEvent.KIND -> {
                ExternalCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HardcopyCitationEvent.KIND -> {
                HardcopyCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PromptCitationEvent.KIND -> {
                PromptCitationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LearningResourceEvent.KIND -> {
                LearningResourceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookshelfDirectoryEvent.KIND -> {
                BookshelfDirectoryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlossomPieceIndexEvent.KIND -> {
                BlossomPieceIndexEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EntityRatingEvent.KIND -> {
                EntityRatingEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PublicationIndexEvent.KIND -> {
                PublicationIndexEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PublicationContentEvent.KIND -> {
                PublicationContentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayReviewEvent.KIND -> {
                RelayReviewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UserTrustedListEvent.KIND -> {
                UserTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EventTrustedListEvent.KIND -> {
                EventTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableTrustedListEvent.KIND -> {
                AddressableTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdTrustedListEvent.KIND -> {
                ExternalIdTrustedListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ListHeaderEvent.KIND -> {
                ListHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableListHeaderEvent.KIND -> {
                AddressableListHeaderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ListItemEvent.KIND -> {
                ListItemEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableListItemEvent.KIND -> {
                AddressableListItemEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RoadEventConfirmationEvent.KIND -> {
                RoadEventConfirmationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RoadEventReportEvent.KIND -> {
                RoadEventReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            IdentityProofEvent.KIND -> {
                IdentityProofEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AssetBundleEvent.KIND -> {
                AssetBundleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TextNoteModificationEvent.KIND -> {
                TextNoteModificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TopEightEvent.KIND -> {
                TopEightEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoCollaborationEvent.KIND -> {
                VideoCollaborationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WakeUpEvent.KIND -> {
                WakeUpEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkoutRecordEvent.KIND -> {
                WorkoutRecordEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExerciseTemplateEvent.KIND -> {
                ExerciseTemplateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkoutTemplateEvent.KIND -> {
                WorkoutTemplateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun claim(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            GeohashPresenceEvent.KIND -> {
                when {
                    tags.any { it.size > 1 && it[0] == "g" } -> GeohashPresenceEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            MintRecommendationEvent.KIND -> {
                when {
                    BallotEvent.isBallot(tags) -> BallotEvent(id, pubKey, createdAt, tags, content, sig)
                    PredictionMarketEvent.isPredictionMarket(tags) -> PredictionMarketEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            KanbanBoardEvent.KIND -> KanbanBoardEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            KanbanCardEvent.KIND -> KanbanCardEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            else -> null
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 36767 -- a shareable theme's name and description; never its colors,
                // font families or URLs, and `content` is empty by spec.
                is ThemeDefinitionEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is FundraiserEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                // kinds 31/32/33 -- what the source is called is the title band;
                // the bibliographic names (author, editor, publisher, container,
                // model) are the keywords beside the citer's summary; the
                // citer's note is the body. Subclasses before the base.
                is HardcopyCitationEvent -> {
                    tiers(
                        event,
                        listOf(event.title(), event.chapterTitle()),
                        listOf(event.summary(), event.author(), event.editor(), event.publishedIn(), event.publishedBy()),
                        event.content,
                    )
                }

                is PromptCitationEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary(), event.author(), event.publishedBy(), event.llm()), event.content)
                }

                is CitationEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary(), event.author(), event.publishedBy()), event.content)
                }

                // kind 30142 -- both vocabularies' names are titles; descriptions,
                // the author and the facet labels (subjects, types, levels) are
                // the keywords that qualify it.
                is LearningResourceEvent -> {
                    tiers(
                        event,
                        listOf(event.title(), event.alternateTitle()),
                        listOf(event.summary(), event.alternateSummary(), event.author()) + event.facetLabels(),
                        event.content,
                    )
                }

                // kind 38000 (BAO Markets) -- the question is the title, the
                // outcome labels / resolution / cancel reason are short values
                // matched whole, and the social post is the body only when no
                // description supersedes it (see socialPost()).
                is PredictionMarketEvent -> {
                    tiers(
                        event,
                        listOf(event.title()),
                        listOf(event.description()) + event.outcomes() + listOf(event.resolution(), event.cancelReason()),
                        event.socialPost(),
                    )
                }

                is ExerciseTemplateEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is WorkoutRecordEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is WorkoutTemplateEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                // kinds 30296/30297 -- the option labels are the choices a reader
                // picks between: short answer-like values, so they sit in the
                // secondary tier unjoined, as poll options do.
                is InteractiveStoryBaseEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.summary()) + event.optionLabels(), event.content)
                }

                is MusicPlaylistEvent -> {
                    tiers(event, event.title(), event.description(), event.content)
                }

                is MusicTrackEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.artist(), event.album()), event.content)
                }

                // kinds 30392-30395 -- a Trusted List's title is the ONLY
                // human-authored text the family carries (`content` is a machine
                // echo of the membership, the member tags are hex ids, and
                // `metric`/`d` name the computation), so `indexableContent()` is
                // exactly `title()`. Without this branch the fallback below put
                // that title in the TERTIARY tier: a list titled "Verified Human"
                // matched the words on the same rung as a bio that happens to
                // mention them, and lost the prefix/typo columns a title gets.
                is TrustedListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                // kind 1065 now indexes its caption (`content`) too, exactly as
                // kind 1063 does, so it splits the same way.
                is FileStorageHeaderEvent -> {
                    tiers(event, null, event.summary(), event.content)
                }

                is ProfileGalleryEntryEvent -> {
                    tiers(event, null, event.summary(), null)
                }

                // kind 2473 -- a sighting IS its species, under both names: the
                // scientific one from the `n` tag and the vernacular one
                // commonName() parses out of the `alt`. The `alt` itself still
                // goes to the summary tier whole. It is usually just Birdstar's
                // boilerplate wrapper around those two names ("Bird detection:
                // <Common> (<Scientific>)"), so this repeats them in a second
                // role -- but only commonName()'s PREFIX match decides that the
                // alt is boilerplate, and a publisher can write anything after
                // the parenthetical. Dropping the alt on a prefix match lost that
                // tail from every role, which is precisely the drift against
                // indexableContent() this file exists to prevent: the repeat
                // costs a duplicate in the weakest role, the drop cost recall.
                is BirdDetectionEvent -> {
                    tiers(event, listOf(event.speciesName(), event.commonName()), listOf(event.summary()), null)
                }

                // kind 12473 is a life LIST, not a sighting: its species names are
                // an unbounded collection, so they sit in the secondary tier with
                // a torrent's file names rather than claiming the title band once
                // per bird.
                is BirdexEvent -> {
                    tiers(event, emptyList(), listOf(event.summary()) + event.speciesNames(), null)
                }

                // kind 38192 -- the save's title is a title; region and filename
                // are the keywords beside it, like a torrent's file names.
                is Ps1SaveEvent -> {
                    tiers(event, listOf(event.saveTitle()), listOf(event.summary(), event.region(), event.filename()), null)
                }

                // kinds 30301 / 30302 -- a Kanban board or card is found by its title; the description
                // qualifies it, as a list's does.
                is KanbanBoardEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is KanbanCardEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 30301 (WalletScrutiny) -- the one-line description names what was reproduced;
                // the markdown report is the body.
                is BuildVerificationEvent -> {
                    tiers(event, event.description(), null, event.report())
                }

                is AudioTrackEvent -> {
                    tiers(event, event.subject(), null, null)
                }

                // kind 1010 -- `content` is the proposed replacement text and
                // `summary` describes the edit, so they split the way kind 1063's
                // summary and body do (indexableContent concatenates them in the
                // other order; the roles, not the order, are what a weighted
                // backend reads).
                is TextNoteModificationEvent -> {
                    tiers(event, null, event.summary(), event.content)
                }

                is ZapPollEvent -> {
                    tiers(event, emptyList(), event.pollOptionsArray().map { it.descriptor }, event.content)
                }

                // kinds 9998/39998/9999/39999 -- a list's or item's names and titles are
                // what it is called, its description and comments what it is about. The
                // `t` values indexableContent() appends are the funnel's hashtag role
                // already, so -- as for 1111/1311/30382 -- they are not passed again, and
                // content is not part of the spec. One branch for all four: an item may
                // carry header tags (the spec's nonstandard method), and the tag helpers
                // read whichever are present. Every tag the NIP does not define is the
                // author's data: its prose values (author, subject, ...) are the text tier,
                // below both; its other values (github-username, isbn, phone, ...) the
                // keywords; its URLs the websites. Nostr's own
                // references (ids, addresses, bech32, relay URLs) stay out of every role.
                is DecentralizedListEvent -> {
                    val authored = event.tags.searchableListAuthoredFields()
                    tiers(
                        event,
                        event.tags.searchableListTitles(),
                        event.tags.searchableListDescriptions(),
                        authored.text,
                        authored.websites,
                    ).let { tiered ->
                        val keywords = cleanAll(authored.keywords).distinct()
                        if (keywords.isEmpty()) tiered else tiered.copy(keywords = keywords)
                    }
                }

                else -> {
                    null
                }
            }
        }

    override val subjectKinds: IntArray =
        intArrayOf(
            UserTrustedListEvent.KIND,
            EventTrustedListEvent.KIND,
            AddressableTrustedListEvent.KIND,
        )

    override fun subjects(event: Event): SubjectReferences? =
        with(SubjectReferences) {
            when (event.kind) {
                UserTrustedListEvent.KIND -> {
                    val keyOf = { tag: Array<String> -> canonicalKey(PubKeyMemberTag.parseKey(tag)) }
                    SubjectReferences(pubKeys = event.tags.mapNotNull(keyOf), scores = event.tags.memberScores(keyOf))
                }

                EventTrustedListEvent.KIND -> {
                    val idOf = { tag: Array<String> -> canonicalKey(EventMemberTag.parseId(tag)) }
                    SubjectReferences(eventIds = event.tags.mapNotNull(idOf), scores = event.tags.memberScores(idOf))
                }

                AddressableTrustedListEvent.KIND -> {
                    val addressOf = { tag: Array<String> -> canonicalAddress(AddressMemberTag.parseAddressId(tag)) }
                    SubjectReferences(addresses = event.tags.mapNotNull(addressOf), scores = event.tags.memberScores(addressOf))
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    override val jsonCodecs: List<JsonCodec<*>> get() = Codecs.LIST

    companion object {
        // Built on first use: building the serializers loads kotlinx.serialization, which only a
        // user of these messages pays for, not every app that constructs the module.
        private object Codecs {
            val LIST: List<JsonCodec<*>> =
                listOf(
                    JsonCodec(OfferRequest::class, OfferRequestKSerializer),
                    JsonCodec(OfferResponse::class, OfferResponseKSerializer),
                    JsonCodec(OfferReceipt::class, OfferReceiptKSerializer),
                    JsonCodec(DebitRequest::class, DebitRequestKSerializer),
                    JsonCodec(DebitResponse::class, DebitResponseKSerializer),
                    JsonCodec(ManageRequest::class, ManageRequestKSerializer),
                    JsonCodec(ManageResponse::class, ManageResponseKSerializer),
                )
        }

        private const val PROBE_ID = "0"

        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    AudioHeaderEvent.KIND to KindName("Audio Header", null),
                    AudioTrackEvent.KIND to KindName("Audio Track", null),
                    MusicTrackEvent.KIND to KindName("Music Track", null),
                    MusicPlaylistEvent.KIND to KindName("Music Playlist", null),
                    AttestationEvent.KIND to KindName("Attestation", null),
                    AttestationRequestEvent.KIND to KindName("Attestation Request", null),
                    AttestorRecommendationEvent.KIND to KindName("Attestor Recommendation", null),
                    AttestorProficiencyEvent.KIND to KindName("Attestor Proficiency", null),
                    EphemeralChatEvent.KIND to KindName("Ephemeral Chat", null),
                    EphemeralChatListEvent.KIND to KindName("Ephemeral Chatrooms", null),
                    ProfileGalleryEntryEvent.KIND to KindName("Profile Gallery", null),
                    FileStorageEvent.KIND to KindName("Blob Data", null),
                    FileStorageHeaderEvent.KIND to KindName("Blob Headers", null),
                    FhirResourceEvent.KIND to KindName("Medical Data", null),
                    InteractiveStoryPrologueEvent.KIND to KindName("Adventure Prologue", null),
                    InteractiveStorySceneEvent.KIND to KindName("Adventure Scene", null),
                    InteractiveStoryReadingStateEvent.KIND to KindName("Adventure Reading", null),
                    NNSEvent.KIND to KindName("NNS", null),
                    WorkoutRecordEvent.KIND to KindName("Workouts", null),
                    ZapPollEvent.KIND to KindName("Zap Poll", null),
                    TextNoteModificationEvent.KIND to KindName("Edits", null),
                    VideoCollaborationEvent.KIND to KindName("Video Collaboration", null),
                    WakeUpEvent.KIND to KindName("WakeUp", null),
                    ExternalCitationEvent.KIND to KindName("Citation (Web)", null),
                    HardcopyCitationEvent.KIND to KindName("Citation (Print)", null),
                    PromptCitationEvent.KIND to KindName("Citation (Prompt)", null),
                    LearningResourceEvent.KIND to KindName("Learning Resource", null),
                    BookshelfDirectoryEvent.KIND to KindName("Directory", null),
                    BlossomPieceIndexEvent.KIND to KindName("Blossom Piece Index", null),
                    EntityRatingEvent.KIND to KindName("Rating", null),
                    PublicationIndexEvent.KIND to KindName("Publication", null),
                    PublicationContentEvent.KIND to KindName("Publication Section", null),
                    RelayReviewEvent.KIND to KindName("Relay Review", null),
                    RoadEventReportEvent.KIND to KindName("Road Report", null),
                    RoadEventConfirmationEvent.KIND to KindName("Road Confirmation", null),
                    IdentityProofEvent.KIND to KindName("Cryptographic Identity Proof", null),
                    AssetBundleEvent.KIND to KindName("Asset Bundle (WalletScrutiny)", null),
                    KanbanBoardEvent.KIND to KindName("Kanban Board", null),
                    KanbanCardEvent.KIND to KindName("Kanban Card", null),
                    AdminCommandEvent.KIND to KindName("Nests Admin Command", null),
                    EncryptionKeyListEvent.KIND to KindName("Encryption Keys", null),
                    EncryptionKeyRequestEvent.KIND to KindName("Encryption Key Request", null),
                    EncryptionKeyTransferEvent.KIND to KindName("Encryption Key Transfer", null),
                    BirdexEvent.KIND to KindName("Birdex", null),
                    BirdDetectionEvent.KIND to KindName("Bird Detection", null),
                    Ps1SaveEvent.KIND to KindName("PS1 Save", null),
                    OfferEvent.KIND to KindName("CLINK Offer", null),
                    DebitEvent.KIND to KindName("CLINK Debit", null),
                    ManageEvent.KIND to KindName("CLINK Manage", null),
                    UserTrustedListEvent.KIND to KindName("Trusted List of Pubkeys", null),
                    EventTrustedListEvent.KIND to KindName("Trusted List of Events", null),
                    AddressableTrustedListEvent.KIND to KindName("Trusted List of Addressables", null),
                    ExternalIdTrustedListEvent.KIND to KindName("Trusted List of External IDs", null),
                    ListHeaderEvent.KIND to KindName("Decentralized List", null),
                    AddressableListHeaderEvent.KIND to KindName("Editable Decentralized List", null),
                    ListItemEvent.KIND to KindName("Decentralized List Item", null),
                    AddressableListItemEvent.KIND to KindName("Editable Decentralized List Item", null),
                    ExerciseTemplateEvent.KIND to KindName("Exercise Template", null),
                    WorkoutTemplateEvent.KIND to KindName("Workout Template", null),
                    FundraiserEvent.KIND to KindName("Fundraiser", null),
                    EbookEvent.KIND to KindName("Ebook", null),
                    MagazineEvent.KIND to KindName("Magazine", null),
                    MagazineIssueEvent.KIND to KindName("Magazine Issue", null),
                    ThemeDefinitionEvent.KIND to KindName("Theme", null),
                    ActiveProfileThemeEvent.KIND to KindName("Profile Theme", null),
                    PostingStreakEvent.KIND to KindName("Posting Streak", null),
                    TopEightEvent.KIND to KindName("Top 8", null),
                    GeohashChatEvent.KIND to KindName("Geohash Chat", null),
                )
        }
    }
}

/** `reference -> score` for every member whose tag carries a score on the 0..100 scale. */
private fun TagArray.memberScores(referenceOf: (Array<String>) -> String?): Map<String, Int> {
    var scores: MutableMap<String, Int>? = null
    for (tag in this) {
        val score = MemberTagFields.score(tag) ?: continue
        val reference = referenceOf(tag) ?: continue
        (scores ?: LinkedHashMap<String, Int>().also { scores = it })[reference] = score
    }
    return scores ?: emptyMap()
}
