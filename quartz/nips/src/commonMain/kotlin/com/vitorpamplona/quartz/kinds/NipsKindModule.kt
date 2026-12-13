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
@file:Suppress("DEPRECATION") // still builds the deprecated kinds, as EventFactory did

package com.vitorpamplona.quartz.kinds

import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.application.SoftwareApplicationEvent
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.asset.SoftwareAssetEvent
import com.vitorpamplona.quartz.experimental.nipsOnNostr.NipTextEvent
import com.vitorpamplona.quartz.feedDefinition.FeedDefinitionEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.crypto.EventHasher
import com.vitorpamplona.quartz.nip01Core.hints.SubjectReferences
import com.vitorpamplona.quartz.nip01Core.metadata.MetadataEvent
import com.vitorpamplona.quartz.nip01Core.tags.aTag.ATag
import com.vitorpamplona.quartz.nip01Core.tags.dTag.dTag
import com.vitorpamplona.quartz.nip01Core.tags.events.ETag
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag
import com.vitorpamplona.quartz.nip02FollowList.ContactListEvent
import com.vitorpamplona.quartz.nip03Timestamp.OtsEvent
import com.vitorpamplona.quartz.nip04Dm.messages.EncryptedDmEvent
import com.vitorpamplona.quartz.nip10Notes.TextNoteEvent
import com.vitorpamplona.quartz.nip14Subject.subject
import com.vitorpamplona.quartz.nip15Marketplace.auction.AuctionEvent
import com.vitorpamplona.quartz.nip15Marketplace.bid.BidEvent
import com.vitorpamplona.quartz.nip15Marketplace.bidConfirmation.BidConfirmationEvent
import com.vitorpamplona.quartz.nip15Marketplace.marketplace.MarketplaceEvent
import com.vitorpamplona.quartz.nip15Marketplace.product.ProductEvent
import com.vitorpamplona.quartz.nip15Marketplace.stall.StallEvent
import com.vitorpamplona.quartz.nip17Dm.files.ChatMessageEncryptedFileHeaderEvent
import com.vitorpamplona.quartz.nip17Dm.messages.ChatMessageEvent
import com.vitorpamplona.quartz.nip17Dm.settings.DmRelayListEvent
import com.vitorpamplona.quartz.nip18Reposts.GenericRepostEvent
import com.vitorpamplona.quartz.nip18Reposts.RepostEvent
import com.vitorpamplona.quartz.nip22Comments.CommentEvent
import com.vitorpamplona.quartz.nip23LongContent.LongFormContentEvent
import com.vitorpamplona.quartz.nip23LongContent.draft.LongFormDraftEvent
import com.vitorpamplona.quartz.nip25Reactions.ExternalReactionEvent
import com.vitorpamplona.quartz.nip25Reactions.ReactionEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelCreateEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelHideMessageEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMetadataEvent
import com.vitorpamplona.quartz.nip28PublicChat.admin.ChannelMuteUserEvent
import com.vitorpamplona.quartz.nip28PublicChat.list.PublicChatListEvent
import com.vitorpamplona.quartz.nip28PublicChat.message.ChannelMessageEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupAdminsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMembersEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupParticipantsEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupRolesEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.CreateGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.DeleteGroupEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupCreateInviteEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupDeleteEventEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupEditMetadataEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupPutUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupRemoveUserEvent
import com.vitorpamplona.quartz.nip29RelayGroups.moderation.GroupUpdatePinListEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupJoinRequestEvent
import com.vitorpamplona.quartz.nip29RelayGroups.request.GroupLeaveRequestEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.pack.EmojiPackEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.selection.EmojiListEvent
import com.vitorpamplona.quartz.nip30CustomEmoji.stickers.StickerPackEvent
import com.vitorpamplona.quartz.nip32Labeling.LabelEvent
import com.vitorpamplona.quartz.nip34Git.ci.coordinatorAdvertisement.CiCoordinatorAdvertisementEvent
import com.vitorpamplona.quartz.nip34Git.ci.jobResult.CiJobResultEvent
import com.vitorpamplona.quartz.nip34Git.ci.manualTrigger.CiManualTriggerEvent
import com.vitorpamplona.quartz.nip34Git.ci.repositoryStatus.CiRepositoryStatusEvent
import com.vitorpamplona.quartz.nip34Git.ci.requestReadiness.CiRequestReadinessListEvent
import com.vitorpamplona.quartz.nip34Git.ci.secretUpdate.CiSecretUpdateEvent
import com.vitorpamplona.quartz.nip34Git.ci.serviceRequest.CiServiceRequestEvent
import com.vitorpamplona.quartz.nip34Git.ci.serviceStop.CiServiceStopEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowProgress.CiWorkflowProgressEvent
import com.vitorpamplona.quartz.nip34Git.ci.workflowResult.CiWorkflowResultEvent
import com.vitorpamplona.quartz.nip34Git.coverNote.GitCoverNoteEvent
import com.vitorpamplona.quartz.nip34Git.grasp.UserGraspListEvent
import com.vitorpamplona.quartz.nip34Git.issue.GitIssueEvent
import com.vitorpamplona.quartz.nip34Git.patch.GitPatchEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestEvent
import com.vitorpamplona.quartz.nip34Git.pr.GitPullRequestUpdateEvent
import com.vitorpamplona.quartz.nip34Git.reply.GitReplyEvent
import com.vitorpamplona.quartz.nip34Git.repository.GitRepositoryEvent
import com.vitorpamplona.quartz.nip34Git.review.GitReviewEvent
import com.vitorpamplona.quartz.nip34Git.state.GitRepositoryStateEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusAppliedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusClosedEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusDraftEvent
import com.vitorpamplona.quartz.nip34Git.status.GitStatusOpenEvent
import com.vitorpamplona.quartz.nip35Torrents.TorrentCommentEvent
import com.vitorpamplona.quartz.nip35Torrents.TorrentEvent
import com.vitorpamplona.quartz.nip37Drafts.DraftWrapEvent
import com.vitorpamplona.quartz.nip37Drafts.privateOutbox.PrivateOutboxRelayListEvent
import com.vitorpamplona.quartz.nip38UserStatus.UserStatusEvent
import com.vitorpamplona.quartz.nip39ExtIdentities.ExternalIdentitiesEvent
import com.vitorpamplona.quartz.nip43RelayMembers.addMember.RelayAddMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.inviteRequest.RelayInviteRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.joinRequest.RelayJoinRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.leaveRequest.RelayLeaveRequestEvent
import com.vitorpamplona.quartz.nip43RelayMembers.list.RelayMembershipListEvent
import com.vitorpamplona.quartz.nip43RelayMembers.removeMember.RelayRemoveMemberEvent
import com.vitorpamplona.quartz.nip43RelayMembers.roles.RelayRoleEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcInfoEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcNotificationEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcRequestEvent
import com.vitorpamplona.quartz.nip47WalletConnect.events.NwcResponseEvent
import com.vitorpamplona.quartz.nip47WalletConnect.kotlinSerialization.Nip47NotificationKSerializer
import com.vitorpamplona.quartz.nip47WalletConnect.kotlinSerialization.Nip47RequestKSerializer
import com.vitorpamplona.quartz.nip47WalletConnect.kotlinSerialization.Nip47ResponseKSerializer
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Notification
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Request
import com.vitorpamplona.quartz.nip47WalletConnect.rpc.Response
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor
import com.vitorpamplona.quartz.nip50Search.SearchRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.PinListEvent
import com.vitorpamplona.quartz.nip51Lists.appCurationSet.AppCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.articleCurationSet.ArticleCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.BookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkList.OldBookmarkListEvent
import com.vitorpamplona.quartz.nip51Lists.bookmarkSet.BookmarkSetEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteAlgoFeedsList.FavoriteAlgoFeedsListEvent
import com.vitorpamplona.quartz.nip51Lists.favoriteFollowSetsList.FavoriteFollowSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.followSet.FollowSetEvent
import com.vitorpamplona.quartz.nip51Lists.geohashList.GeohashListEvent
import com.vitorpamplona.quartz.nip51Lists.gitAuthorList.GitAuthorListEvent
import com.vitorpamplona.quartz.nip51Lists.gitRepositoryList.GitRepositoryListEvent
import com.vitorpamplona.quartz.nip51Lists.goodWikiAuthorList.GoodWikiAuthorListEvent
import com.vitorpamplona.quartz.nip51Lists.goodWikiRelayList.GoodWikiRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.interestList.InterestListEvent
import com.vitorpamplona.quartz.nip51Lists.interestSet.InterestSetEvent
import com.vitorpamplona.quartz.nip51Lists.kindMuteSet.KindMuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.mediaFollowList.MediaFollowListEvent
import com.vitorpamplona.quartz.nip51Lists.mediaStarterPack.MediaStarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.muteList.MuteListEvent
import com.vitorpamplona.quartz.nip51Lists.muteSet.MuteSetEvent
import com.vitorpamplona.quartz.nip51Lists.pictureCurationSet.PictureCurationSetEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BlockedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.BroadcastRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.FavoriteRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.IndexerRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.ProxyRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relayLists.TrustedRelayListEvent
import com.vitorpamplona.quartz.nip51Lists.relaySets.RelaySetEvent
import com.vitorpamplona.quartz.nip51Lists.releaseArtifactSet.ReleaseArtifactSetEvent
import com.vitorpamplona.quartz.nip51Lists.simpleGroupList.SimpleGroupListEvent
import com.vitorpamplona.quartz.nip51Lists.starterPack.StarterPackEvent
import com.vitorpamplona.quartz.nip51Lists.subscribedMuteSetsList.SubscribedMuteSetsListEvent
import com.vitorpamplona.quartz.nip51Lists.videoCurationSet.VideoCurationSetEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.day.CalendarDateSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.appt.time.CalendarTimeSlotEvent
import com.vitorpamplona.quartz.nip52Calendar.calendar.CalendarCollectionEvent
import com.vitorpamplona.quartz.nip52Calendar.rsvp.CalendarRSVPEvent
import com.vitorpamplona.quartz.nip53LiveActivities.chat.LiveActivitiesChatMessageEvent
import com.vitorpamplona.quartz.nip53LiveActivities.clip.LiveActivitiesClipEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingRoomEvent
import com.vitorpamplona.quartz.nip53LiveActivities.meetingSpaces.MeetingSpaceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.nestsServers.NestsServersEvent
import com.vitorpamplona.quartz.nip53LiveActivities.presence.MeetingRoomPresenceEvent
import com.vitorpamplona.quartz.nip53LiveActivities.raid.LiveActivitiesRaidEvent
import com.vitorpamplona.quartz.nip53LiveActivities.streaming.LiveActivitiesEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiArticleEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiMergeAcceptanceEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiMergeRequestEvent
import com.vitorpamplona.quartz.nip54Wiki.WikiRedirectEvent
import com.vitorpamplona.quartz.nip56Reports.ReportEvent
import com.vitorpamplona.quartz.nip58Badges.accepted.AcceptedBadgeSetEvent
import com.vitorpamplona.quartz.nip58Badges.award.BadgeAwardEvent
import com.vitorpamplona.quartz.nip58Badges.definition.BadgeDefinitionEvent
import com.vitorpamplona.quartz.nip58Badges.profile.ProfileBadgesEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.NamedSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.RootSiteEvent
import com.vitorpamplona.quartz.nip5aStaticWebsites.SiteSnapshotEvent
import com.vitorpamplona.quartz.nip5dNapplets.named.NamedNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.root.RootNappletEvent
import com.vitorpamplona.quartz.nip5dNapplets.snapshot.NappletSnapshotEvent
import com.vitorpamplona.quartz.nip64Chess.challenge.accept.LiveChessGameAcceptEvent
import com.vitorpamplona.quartz.nip64Chess.challenge.offer.LiveChessGameChallengeEvent
import com.vitorpamplona.quartz.nip64Chess.draw.LiveChessDrawOfferEvent
import com.vitorpamplona.quartz.nip64Chess.end.LiveChessGameEndEvent
import com.vitorpamplona.quartz.nip64Chess.game.ChessGameEvent
import com.vitorpamplona.quartz.nip64Chess.jester.JesterEvent
import com.vitorpamplona.quartz.nip64Chess.move.LiveChessMoveEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.discovery.RelayDiscoveryEvent
import com.vitorpamplona.quartz.nip66RelayMonitor.monitor.RelayMonitorEvent
import com.vitorpamplona.quartz.nip68Picture.PictureEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.P2POrderEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDevFee.MostroDevFeePaymentEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDispute.MostroDisputeEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroDispute.UnrecognizedKind38386Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroInfo.MostroInfoEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroInfo.UnrecognizedKind38385Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroRating.MostroUserRatingEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.mostroRating.UnrecognizedKind38384Event
import com.vitorpamplona.quartz.nip69P2pOrderEvents.robosatsRating.RoboSatsCoordinatorRatingEvent
import com.vitorpamplona.quartz.nip69P2pOrderEvents.robosatsRating.UnrecognizedKind31986Event
import com.vitorpamplona.quartz.nip71Video.AddressableNormalVideoEvent
import com.vitorpamplona.quartz.nip71Video.AddressableShortVideoEvent
import com.vitorpamplona.quartz.nip71Video.AddressableVideoEvent
import com.vitorpamplona.quartz.nip71Video.RegularVideoEvent
import com.vitorpamplona.quartz.nip71Video.VideoNormalEvent
import com.vitorpamplona.quartz.nip71Video.VideoShortEvent
import com.vitorpamplona.quartz.nip71Video.textTrack.TextTrackEvent
import com.vitorpamplona.quartz.nip71Video.views.VideoViewEvent
import com.vitorpamplona.quartz.nip72ModCommunities.approval.CommunityPostApprovalEvent
import com.vitorpamplona.quartz.nip72ModCommunities.definition.CommunityDefinitionEvent
import com.vitorpamplona.quartz.nip72ModCommunities.follow.CommunityListEvent
import com.vitorpamplona.quartz.nip72ModCommunities.rules.CommunityRulesEvent
import com.vitorpamplona.quartz.nip75ZapGoals.ZapGoalEvent
import com.vitorpamplona.quartz.nip78AppData.AppDataEvent
import com.vitorpamplona.quartz.nip78AppData.AppSpecificDataEvent
import com.vitorpamplona.quartz.nip7DThreads.ThreadEvent
import com.vitorpamplona.quartz.nip84Highlights.HighlightEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.addressables.AddressableAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.events.EventAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.externalIds.ExternalIdAssertionEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.list.TrustProviderListEvent
import com.vitorpamplona.quartz.nip85TrustedAssertions.users.UserAssertionEvent
import com.vitorpamplona.quartz.nip88Polls.poll.PollEvent
import com.vitorpamplona.quartz.nip88Polls.response.PollResponseEvent
import com.vitorpamplona.quartz.nip89AppHandlers.definition.AppDefinitionEvent
import com.vitorpamplona.quartz.nip89AppHandlers.recommendation.AppRecommendationEvent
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
import com.vitorpamplona.quartz.nip94FileMetadata.FileMetadataEvent
import com.vitorpamplona.quartz.nip96FileStorage.config.FileServersEvent
import com.vitorpamplona.quartz.nip99Classifieds.ClassifiedsEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.ProductCollectionEvent
import com.vitorpamplona.quartz.nip99Classifieds.collection.UnrecognizedKind30405Event
import com.vitorpamplona.quartz.nip99Classifieds.review.ProductReviewEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.ShippingOptionEvent
import com.vitorpamplona.quartz.nip99Classifieds.shipping.UnrecognizedKind30406Event
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceEvent
import com.vitorpamplona.quartz.nipA0VoiceMessages.VoiceReplyEvent
import com.vitorpamplona.quartz.nipA3PaymentTargets.PaymentTargetsEvent
import com.vitorpamplona.quartz.nipA4PublicMessages.PublicMessageEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallAnswerEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallHangupEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallIceCandidateEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallOfferEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallRejectEvent
import com.vitorpamplona.quartz.nipACWebRtcCalls.events.CallRenegotiateEvent
import com.vitorpamplona.quartz.nipB0WebBookmarks.WebBookmarkEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.intent.Bolt12ZapIntentEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.offer.Bolt12OfferListEvent
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.zap.Bolt12ZapEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomAuthorizationEvent
import com.vitorpamplona.quartz.nipB7Blossom.BlossomServersEvent
import com.vitorpamplona.quartz.nipBCOnchainZaps.zap.OnchainZapEvent
import com.vitorpamplona.quartz.nipC0CodeSnippets.CodeSnippetEvent
import com.vitorpamplona.quartz.nipC7Chats.ChatEvent
import com.vitorpamplona.quartz.nipCCGeocaching.curation.GeocacheCurationListEvent
import com.vitorpamplona.quartz.nipCCGeocaching.foundLog.GeocacheFoundLogEvent
import com.vitorpamplona.quartz.nipCCGeocaching.listing.GeocacheListingEvent
import com.vitorpamplona.quartz.nipCCGeocaching.verification.GeocacheVerificationEvent
import com.vitorpamplona.quartz.nipF4Podcasts.authored.AuthoredPodcastsEvent
import com.vitorpamplona.quartz.nipF4Podcasts.episode.PodcastEpisodeEvent
import com.vitorpamplona.quartz.nipF4Podcasts.favorites.FavoritePodcastsListEvent
import com.vitorpamplona.quartz.nipF4Podcasts.metadata.PodcastMetadataEvent
import com.vitorpamplona.quartz.nipFAAgentKeys.AgentKeyEvent
import com.vitorpamplona.quartz.nipFBScheduledTasks.ScheduledTaskEvent
import com.vitorpamplona.quartz.nipFCMavenRepositories.release.MavenReleaseEvent
import com.vitorpamplona.quartz.nipFCMavenRepositories.snapshot.MavenSnapshotEvent
import com.vitorpamplona.quartz.nipXXPrivateNoteStorage.PnsEvent
import com.vitorpamplona.quartz.nipXXPushNotifications.deregistration.PushDeregistrationEvent
import com.vitorpamplona.quartz.nipXXPushNotifications.preferences.PushPreferencesEvent
import com.vitorpamplona.quartz.nipXXPushNotifications.registration.PushRegistrationEvent

/**
 * The kinds of every standard NIP kind outside core. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class NipsKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            AcceptedBadgeSetEvent.KIND,
            ContactListEvent.KIND,
            ExternalIdentitiesEvent.KIND,
            MetadataEvent.KIND,
            AgentKeyEvent.KIND,
            AppCurationSetEvent.KIND,
            AppDefinitionEvent.KIND,
            AppRecommendationEvent.KIND,
            AppDataEvent.KIND,
            AppSpecificDataEvent.KIND,
            ArticleCurationSetEvent.KIND,
            AuctionEvent.KIND,
            BadgeAwardEvent.KIND,
            BadgeDefinitionEvent.KIND,
            BidEvent.KIND,
            BidConfirmationEvent.KIND,
            BlockedRelayListEvent.KIND,
            BlossomServersEvent.KIND,
            NestsServersEvent.KIND,
            BlossomAuthorizationEvent.KIND,
            BroadcastRelayListEvent.KIND,
            BookmarkListEvent.KIND,
            OldBookmarkListEvent.KIND,
            CalendarDateSlotEvent.KIND,
            CalendarCollectionEvent.KIND,
            CalendarTimeSlotEvent.KIND,
            CalendarRSVPEvent.KIND,
            CallAnswerEvent.KIND,
            CallHangupEvent.KIND,
            CallIceCandidateEvent.KIND,
            CallOfferEvent.KIND,
            CallRejectEvent.KIND,
            CallRenegotiateEvent.KIND,
            ChatEvent.KIND,
            GroupPutUserEvent.KIND,
            GroupRemoveUserEvent.KIND,
            GroupEditMetadataEvent.KIND,
            GroupDeleteEventEvent.KIND,
            CreateGroupEvent.KIND,
            DeleteGroupEvent.KIND,
            GroupCreateInviteEvent.KIND,
            GroupJoinRequestEvent.KIND,
            GroupLeaveRequestEvent.KIND,
            GroupMetadataEvent.KIND,
            GroupAdminsEvent.KIND,
            GroupMembersEvent.KIND,
            GroupRolesEvent.KIND,
            GroupParticipantsEvent.KIND,
            GroupPinnedEvent.KIND,
            GroupUpdatePinListEvent.KIND,
            ChessGameEvent.KIND,
            CodeSnippetEvent.KIND,
            FavoriteRelayListEvent.KIND,
            JesterEvent.KIND,
            LiveChessGameChallengeEvent.KIND,
            LiveChessGameAcceptEvent.KIND,
            LiveChessMoveEvent.KIND,
            LiveChessGameEndEvent.KIND,
            LiveChessDrawOfferEvent.KIND,
            ChannelCreateEvent.KIND,
            ChannelHideMessageEvent.KIND,
            PublicChatListEvent.KIND,
            ChannelMessageEvent.KIND,
            ChannelMetadataEvent.KIND,
            ChannelMuteUserEvent.KIND,
            ChatMessageEncryptedFileHeaderEvent.KIND,
            ChatMessageEvent.KIND,
            DmRelayListEvent.KIND,
            ClassifiedsEvent.KIND,
            ProductCollectionEvent.KIND,
            ShippingOptionEvent.KIND,
            ProductReviewEvent.KIND,
            CommentEvent.KIND,
            CommunityDefinitionEvent.KIND,
            CommunityListEvent.KIND,
            CommunityPostApprovalEvent.KIND,
            CommunityRulesEvent.KIND,
            DraftWrapEvent.KIND,
            EmojiPackEvent.KIND,
            StickerPackEvent.KIND,
            EmojiListEvent.KIND,
            FeedDefinitionEvent.KIND,
            FileMetadataEvent.KIND,
            FileServersEvent.KIND,
            StarterPackEvent.KIND,
            GenericRepostEvent.KIND,
            GeocacheListingEvent.KIND,
            GeocacheFoundLogEvent.KIND,
            GeocacheVerificationEvent.KIND,
            GeocacheCurationListEvent.KIND,
            GeohashListEvent.KIND,
            GitAuthorListEvent.KIND,
            GitRepositoryListEvent.KIND,
            GitIssueEvent.KIND,
            GitReplyEvent.KIND,
            GitPatchEvent.KIND,
            GitPullRequestEvent.KIND,
            GitPullRequestUpdateEvent.KIND,
            GitRepositoryEvent.KIND,
            GitRepositoryStateEvent.KIND,
            GitStatusOpenEvent.KIND,
            GitStatusAppliedEvent.KIND,
            GitStatusClosedEvent.KIND,
            GitStatusDraftEvent.KIND,
            GitCoverNoteEvent.KIND,
            GitReviewEvent.KIND,
            CiManualTriggerEvent.KIND,
            CiJobResultEvent.KIND,
            CiWorkflowResultEvent.KIND,
            CiServiceRequestEvent.KIND,
            CiServiceStopEvent.KIND,
            CiWorkflowProgressEvent.KIND,
            CiCoordinatorAdvertisementEvent.KIND,
            CiRequestReadinessListEvent.KIND,
            CiRepositoryStatusEvent.KIND,
            CiSecretUpdateEvent.KIND,
            UserGraspListEvent.KIND,
            GoodWikiAuthorListEvent.KIND,
            GoodWikiRelayListEvent.KIND,
            ZapGoalEvent.KIND,
            FavoriteAlgoFeedsListEvent.KIND,
            FavoriteFollowSetsListEvent.KIND,
            SubscribedMuteSetsListEvent.KIND,
            InterestListEvent.KIND,
            HighlightEvent.KIND,
            IndexerRelayListEvent.KIND,
            InterestSetEvent.KIND,
            LabelEvent.KIND,
            KindMuteSetEvent.KIND,
            MuteSetEvent.KIND,
            BookmarkSetEvent.KIND,
            LiveActivitiesChatMessageEvent.KIND,
            LiveActivitiesClipEvent.KIND,
            LiveActivitiesEvent.KIND,
            LiveActivitiesRaidEvent.KIND,
            LongFormContentEvent.KIND,
            LongFormDraftEvent.KIND,
            MarketplaceEvent.KIND,
            MeetingRoomEvent.KIND,
            MeetingRoomPresenceEvent.KIND,
            MeetingSpaceEvent.KIND,
            MediaFollowListEvent.KIND,
            MediaStarterPackEvent.KIND,
            MuteListEvent.KIND,
            NamedSiteEvent.KIND,
            NappletSnapshotEvent.KIND,
            RootNappletEvent.KIND,
            NamedNappletEvent.KIND,
            NipTextEvent.KIND,
            NwcRequestEvent.KIND,
            NwcResponseEvent.KIND,
            NwcInfoEvent.KIND,
            NwcNotificationEvent.KIND,
            NwcNotificationEvent.LEGACY_KIND,
            DvmStatusEvent.KIND,
            DvmHeartbeatEvent.KIND,
            DvmTextExtractionRequestEvent.KIND,
            DvmTextExtractionResponseEvent.KIND,
            DvmSummarizationRequestEvent.KIND,
            DvmSummarizationResponseEvent.KIND,
            DvmTranslationRequestEvent.KIND,
            DvmTranslationResponseEvent.KIND,
            DvmTextGenerationRequestEvent.KIND,
            DvmTextGenerationResponseEvent.KIND,
            DvmImageGenerationRequestEvent.KIND,
            DvmImageGenerationResponseEvent.KIND,
            DvmVideoConversionRequestEvent.KIND,
            DvmVideoConversionResponseEvent.KIND,
            DvmVideoTranslationRequestEvent.KIND,
            DvmVideoTranslationResponseEvent.KIND,
            DvmImageToVideoRequestEvent.KIND,
            DvmImageToVideoResponseEvent.KIND,
            DvmTextToSpeechRequestEvent.KIND,
            DvmTextToSpeechResponseEvent.KIND,
            DvmContentDiscoveryRequestEvent.KIND,
            DvmContentDiscoveryResponseEvent.KIND,
            DvmUserDiscoveryRequestEvent.KIND,
            DvmUserDiscoveryResponseEvent.KIND,
            DvmContentSearchRequestEvent.KIND,
            DvmContentSearchResponseEvent.KIND,
            DvmPeopleSearchRequestEvent.KIND,
            DvmPeopleSearchResponseEvent.KIND,
            DvmEventCountRequestEvent.KIND,
            DvmEventCountResponseEvent.KIND,
            DvmMalwareScanRequestEvent.KIND,
            DvmMalwareScanResponseEvent.KIND,
            DvmEventTimestampingRequestEvent.KIND,
            DvmEventTimestampingResponseEvent.KIND,
            DvmOpReturnRequestEvent.KIND,
            DvmOpReturnResponseEvent.KIND,
            DvmEventPublishScheduleRequestEvent.KIND,
            DvmEventPublishScheduleResponseEvent.KIND,
            DvmEventPowDelegationRequestEvent.KIND,
            DvmEventPowDelegationResponseEvent.KIND,
            OnchainZapEvent.KIND,
            Bolt12ZapEvent.KIND,
            Bolt12ZapIntentEvent.KIND,
            Bolt12OfferListEvent.KIND,
            OtsEvent.KIND,
            PaymentTargetsEvent.KIND,
            FollowSetEvent.KIND,
            PictureCurationSetEvent.KIND,
            P2POrderEvent.KIND,
            MostroUserRatingEvent.KIND,
            MostroInfoEvent.KIND,
            MostroDisputeEvent.KIND,
            MostroDevFeePaymentEvent.KIND,
            RoboSatsCoordinatorRatingEvent.KIND,
            PictureEvent.KIND,
            PinListEvent.KIND,
            PnsEvent.KIND,
            ProfileBadgesEvent.KIND,
            PollEvent.KIND,
            PollResponseEvent.KIND,
            PodcastMetadataEvent.KIND,
            PodcastEpisodeEvent.KIND,
            AuthoredPodcastsEvent.KIND,
            FavoritePodcastsListEvent.KIND,
            ProductEvent.KIND,
            EncryptedDmEvent.KIND,
            PrivateOutboxRelayListEvent.KIND,
            ProxyRelayListEvent.KIND,
            PublicMessageEvent.KIND,
            ReactionEvent.KIND,
            ExternalReactionEvent.KIND,
            WikiMergeRequestEvent.KIND,
            WikiMergeAcceptanceEvent.KIND,
            WikiRedirectEvent.KIND,
            UserAssertionEvent.KIND,
            EventAssertionEvent.KIND,
            AddressableAssertionEvent.KIND,
            ExternalIdAssertionEvent.KIND,
            RelayAddMemberEvent.KIND,
            RelayRemoveMemberEvent.KIND,
            RelayMembershipListEvent.KIND,
            RelayRoleEvent.KIND,
            RelayJoinRequestEvent.KIND,
            RelayInviteRequestEvent.KIND,
            RelayLeaveRequestEvent.KIND,
            RelayDiscoveryEvent.KIND,
            RelayMonitorEvent.KIND,
            ReleaseArtifactSetEvent.KIND,
            RelaySetEvent.KIND,
            ReportEvent.KIND,
            RootSiteEvent.KIND,
            SiteSnapshotEvent.KIND,
            RepostEvent.KIND,
            SearchRelayListEvent.KIND,
            SimpleGroupListEvent.KIND,
            SoftwareApplicationEvent.KIND,
            SoftwareAssetEvent.KIND,
            StallEvent.KIND,
            UserStatusEvent.KIND,
            TextNoteEvent.KIND,
            ThreadEvent.KIND,
            TorrentEvent.KIND,
            TorrentCommentEvent.KIND,
            TrustedRelayListEvent.KIND,
            TrustProviderListEvent.KIND,
            VideoCurationSetEvent.KIND,
            AddressableNormalVideoEvent.KIND,
            AddressableShortVideoEvent.KIND,
            TextTrackEvent.KIND,
            VideoViewEvent.KIND,
            PushRegistrationEvent.KIND,
            PushDeregistrationEvent.KIND,
            PushPreferencesEvent.KIND,
            VideoNormalEvent.KIND,
            VideoShortEvent.KIND,
            VoiceEvent.KIND,
            VoiceReplyEvent.KIND,
            WebBookmarkEvent.KIND,
            WikiArticleEvent.KIND,
            ScheduledTaskEvent.KIND,
            MavenReleaseEvent.KIND,
            MavenSnapshotEvent.KIND,
        )

    // Split in parts: one `when` over every kind compiles past HotSpot's 8,000-byte limit for JIT
    // compilation (DontCompileHugeMethods), and parsing would run in the interpreter. Keep each
    // part around 110 kinds.
    override fun create(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        createPart1(id, pubKey, createdAt, kind, tags, content, sig)
            ?: createPart2(id, pubKey, createdAt, kind, tags, content, sig)
            ?: createPart3(id, pubKey, createdAt, kind, tags, content, sig)

    private fun createPart1(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            AcceptedBadgeSetEvent.KIND -> {
                AcceptedBadgeSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AgentKeyEvent.KIND -> {
                AgentKeyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppCurationSetEvent.KIND -> {
                AppCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppDefinitionEvent.KIND -> {
                AppDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppRecommendationEvent.KIND -> {
                AppRecommendationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppDataEvent.KIND -> {
                AppDataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AppSpecificDataEvent.KIND -> {
                AppSpecificDataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArticleCurationSetEvent.KIND -> {
                ArticleCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AuctionEvent.KIND -> {
                AuctionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BadgeAwardEvent.KIND -> {
                BadgeAwardEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BadgeDefinitionEvent.KIND -> {
                BadgeDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BidEvent.KIND -> {
                BidEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BidConfirmationEvent.KIND -> {
                BidConfirmationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlockedRelayListEvent.KIND -> {
                BlockedRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlossomServersEvent.KIND -> {
                BlossomServersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NestsServersEvent.KIND -> {
                NestsServersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BlossomAuthorizationEvent.KIND -> {
                BlossomAuthorizationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BroadcastRelayListEvent.KIND -> {
                BroadcastRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookmarkListEvent.KIND -> {
                BookmarkListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            OldBookmarkListEvent.KIND -> {
                OldBookmarkListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarDateSlotEvent.KIND -> {
                CalendarDateSlotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarCollectionEvent.KIND -> {
                CalendarCollectionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarTimeSlotEvent.KIND -> {
                CalendarTimeSlotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CalendarRSVPEvent.KIND -> {
                CalendarRSVPEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallAnswerEvent.KIND -> {
                CallAnswerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallHangupEvent.KIND -> {
                CallHangupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallIceCandidateEvent.KIND -> {
                CallIceCandidateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallOfferEvent.KIND -> {
                CallOfferEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallRejectEvent.KIND -> {
                CallRejectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CallRenegotiateEvent.KIND -> {
                CallRenegotiateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChatEvent.KIND -> {
                ChatEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupPutUserEvent.KIND -> {
                GroupPutUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupRemoveUserEvent.KIND -> {
                GroupRemoveUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupEditMetadataEvent.KIND -> {
                GroupEditMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupDeleteEventEvent.KIND -> {
                GroupDeleteEventEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CreateGroupEvent.KIND -> {
                CreateGroupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DeleteGroupEvent.KIND -> {
                DeleteGroupEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupCreateInviteEvent.KIND -> {
                GroupCreateInviteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupJoinRequestEvent.KIND -> {
                GroupJoinRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupLeaveRequestEvent.KIND -> {
                GroupLeaveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupMetadataEvent.KIND -> {
                GroupMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupAdminsEvent.KIND -> {
                GroupAdminsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupMembersEvent.KIND -> {
                GroupMembersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupRolesEvent.KIND -> {
                GroupRolesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupParticipantsEvent.KIND -> {
                GroupParticipantsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupPinnedEvent.KIND -> {
                GroupPinnedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GroupUpdatePinListEvent.KIND -> {
                GroupUpdatePinListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChessGameEvent.KIND -> {
                ChessGameEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CodeSnippetEvent.KIND -> {
                CodeSnippetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteRelayListEvent.KIND -> {
                FavoriteRelayListEvent(id, pubKey, createdAt, tags, content, sig)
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

            ChannelCreateEvent.KIND -> {
                ChannelCreateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelHideMessageEvent.KIND -> {
                ChannelHideMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PublicChatListEvent.KIND -> {
                PublicChatListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMessageEvent.KIND -> {
                ChannelMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMetadataEvent.KIND -> {
                ChannelMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelMuteUserEvent.KIND -> {
                ChannelMuteUserEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChatMessageEncryptedFileHeaderEvent.KIND -> {
                ChatMessageEncryptedFileHeaderEvent(id.ifBlank { EventHasher.hashId(pubKey, createdAt, kind, tags, content) }, pubKey, createdAt, tags, content, sig)
            }

            ChatMessageEvent.KIND -> {
                ChatMessageEvent(id.ifBlank { EventHasher.hashId(pubKey, createdAt, kind, tags, content) }, pubKey, createdAt, tags, content, sig)
            }

            DmRelayListEvent.KIND -> {
                DmRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ClassifiedsEvent.KIND -> {
                ClassifiedsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductCollectionEvent.KIND -> {
                if (ProductCollectionEvent.isProductCollection(tags)) {
                    ProductCollectionEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30405Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ShippingOptionEvent.KIND -> {
                if (ShippingOptionEvent.isShippingOption(tags)) {
                    ShippingOptionEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind30406Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            ProductReviewEvent.KIND -> {
                ProductReviewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommentEvent.KIND -> {
                CommentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityDefinitionEvent.KIND -> {
                CommunityDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityListEvent.KIND -> {
                CommunityListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityPostApprovalEvent.KIND -> {
                CommunityPostApprovalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CommunityRulesEvent.KIND -> {
                CommunityRulesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DraftWrapEvent.KIND -> {
                DraftWrapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EmojiPackEvent.KIND -> {
                EmojiPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StickerPackEvent.KIND -> {
                StickerPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EmojiListEvent.KIND -> {
                EmojiListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FeedDefinitionEvent.KIND -> {
                FeedDefinitionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FileMetadataEvent.KIND -> {
                FileMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FileServersEvent.KIND -> {
                FileServersEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StarterPackEvent.KIND -> {
                StarterPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GenericRepostEvent.KIND -> {
                GenericRepostEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheListingEvent.KIND -> {
                GeocacheListingEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheFoundLogEvent.KIND -> {
                GeocacheFoundLogEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheVerificationEvent.KIND -> {
                GeocacheVerificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeocacheCurationListEvent.KIND -> {
                GeocacheCurationListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GeohashListEvent.KIND -> {
                GeohashListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitAuthorListEvent.KIND -> {
                GitAuthorListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitRepositoryListEvent.KIND -> {
                GitRepositoryListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitIssueEvent.KIND -> {
                GitIssueEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitReplyEvent.KIND -> {
                GitReplyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitPatchEvent.KIND -> {
                GitPatchEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitPullRequestEvent.KIND -> {
                GitPullRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitPullRequestUpdateEvent.KIND -> {
                GitPullRequestUpdateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitRepositoryEvent.KIND -> {
                GitRepositoryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitRepositoryStateEvent.KIND -> {
                GitRepositoryStateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitStatusOpenEvent.KIND -> {
                GitStatusOpenEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitStatusAppliedEvent.KIND -> {
                GitStatusAppliedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitStatusClosedEvent.KIND -> {
                GitStatusClosedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitStatusDraftEvent.KIND -> {
                GitStatusDraftEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitCoverNoteEvent.KIND -> {
                GitCoverNoteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GitReviewEvent.KIND -> {
                GitReviewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiManualTriggerEvent.KIND -> {
                CiManualTriggerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiJobResultEvent.KIND -> {
                CiJobResultEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiWorkflowResultEvent.KIND -> {
                CiWorkflowResultEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiServiceRequestEvent.KIND -> {
                CiServiceRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiServiceStopEvent.KIND -> {
                CiServiceStopEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiWorkflowProgressEvent.KIND -> {
                CiWorkflowProgressEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiCoordinatorAdvertisementEvent.KIND -> {
                CiCoordinatorAdvertisementEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    private fun createPart2(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            CiRequestReadinessListEvent.KIND -> {
                CiRequestReadinessListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiRepositoryStatusEvent.KIND -> {
                CiRepositoryStatusEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CiSecretUpdateEvent.KIND -> {
                CiSecretUpdateEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UserGraspListEvent.KIND -> {
                UserGraspListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GoodWikiAuthorListEvent.KIND -> {
                GoodWikiAuthorListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            GoodWikiRelayListEvent.KIND -> {
                GoodWikiRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ZapGoalEvent.KIND -> {
                ZapGoalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteAlgoFeedsListEvent.KIND -> {
                FavoriteAlgoFeedsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoriteFollowSetsListEvent.KIND -> {
                FavoriteFollowSetsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SubscribedMuteSetsListEvent.KIND -> {
                SubscribedMuteSetsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InterestListEvent.KIND -> {
                InterestListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HighlightEvent.KIND -> {
                HighlightEvent(id, pubKey, createdAt, tags, content, sig)
            }

            IndexerRelayListEvent.KIND -> {
                IndexerRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            InterestSetEvent.KIND -> {
                InterestSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LabelEvent.KIND -> {
                LabelEvent(id, pubKey, createdAt, tags, content, sig)
            }

            KindMuteSetEvent.KIND -> {
                KindMuteSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MuteSetEvent.KIND -> {
                MuteSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            BookmarkSetEvent.KIND -> {
                BookmarkSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesChatMessageEvent.KIND -> {
                LiveActivitiesChatMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesClipEvent.KIND -> {
                LiveActivitiesClipEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesEvent.KIND -> {
                LiveActivitiesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LiveActivitiesRaidEvent.KIND -> {
                LiveActivitiesRaidEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LongFormContentEvent.KIND -> {
                LongFormContentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            LongFormDraftEvent.KIND -> {
                LongFormDraftEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MarketplaceEvent.KIND -> {
                MarketplaceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingRoomEvent.KIND -> {
                MeetingRoomEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingRoomPresenceEvent.KIND -> {
                MeetingRoomPresenceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MeetingSpaceEvent.KIND -> {
                MeetingSpaceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MediaFollowListEvent.KIND -> {
                MediaFollowListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MediaStarterPackEvent.KIND -> {
                MediaStarterPackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MuteListEvent.KIND -> {
                MuteListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NamedSiteEvent.KIND -> {
                NamedSiteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NappletSnapshotEvent.KIND -> {
                NappletSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RootNappletEvent.KIND -> {
                RootNappletEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NamedNappletEvent.KIND -> {
                NamedNappletEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcRequestEvent.KIND -> {
                NwcRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcResponseEvent.KIND -> {
                NwcResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcInfoEvent.KIND -> {
                NwcInfoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NwcNotificationEvent.LEGACY_KIND -> {
                NwcNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            NipTextEvent.KIND -> {
                NipTextEvent(id, pubKey, createdAt, tags, content, sig)
            }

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

            OnchainZapEvent.KIND -> {
                OnchainZapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Bolt12ZapEvent.KIND -> {
                Bolt12ZapEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Bolt12ZapIntentEvent.KIND -> {
                Bolt12ZapIntentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            Bolt12OfferListEvent.KIND -> {
                Bolt12OfferListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            OtsEvent.KIND -> {
                OtsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PaymentTargetsEvent.KIND -> {
                PaymentTargetsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FollowSetEvent.KIND -> {
                FollowSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PictureCurationSetEvent.KIND -> {
                PictureCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            P2POrderEvent.KIND -> {
                P2POrderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MostroUserRatingEvent.KIND -> {
                if (MostroUserRatingEvent.isMostroRating(tags)) {
                    MostroUserRatingEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38384Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroInfoEvent.KIND -> {
                if (MostroInfoEvent.isMostroInfo(tags)) {
                    MostroInfoEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38385Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroDisputeEvent.KIND -> {
                if (MostroDisputeEvent.isMostroDispute(tags)) {
                    MostroDisputeEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind38386Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            MostroDevFeePaymentEvent.KIND -> {
                MostroDevFeePaymentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RoboSatsCoordinatorRatingEvent.KIND -> {
                if (RoboSatsCoordinatorRatingEvent.isCoordinatorRating(tags)) {
                    RoboSatsCoordinatorRatingEvent(id, pubKey, createdAt, tags, content, sig)
                } else {
                    UnrecognizedKind31986Event(id, pubKey, createdAt, tags, content, sig)
                }
            }

            PictureEvent.KIND -> {
                PictureEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PinListEvent.KIND -> {
                PinListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PnsEvent.KIND -> {
                PnsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProfileBadgesEvent.KIND -> {
                ProfileBadgesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PollEvent.KIND -> {
                PollEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PollResponseEvent.KIND -> {
                PollResponseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PodcastMetadataEvent.KIND -> {
                PodcastMetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PodcastEpisodeEvent.KIND -> {
                PodcastEpisodeEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AuthoredPodcastsEvent.KIND -> {
                AuthoredPodcastsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            FavoritePodcastsListEvent.KIND -> {
                FavoritePodcastsListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductEvent.KIND -> {
                ProductEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EncryptedDmEvent.KIND -> {
                EncryptedDmEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PrivateOutboxRelayListEvent.KIND -> {
                PrivateOutboxRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProxyRelayListEvent.KIND -> {
                ProxyRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PublicMessageEvent.KIND -> {
                PublicMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ReactionEvent.KIND -> {
                ReactionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalReactionEvent.KIND -> {
                ExternalReactionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiMergeRequestEvent.KIND -> {
                WikiMergeRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiMergeAcceptanceEvent.KIND -> {
                WikiMergeAcceptanceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiRedirectEvent.KIND -> {
                WikiRedirectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    private fun createPart3(
        id: HexKey,
        pubKey: HexKey,
        createdAt: Long,
        kind: Int,
        tags: TagArray,
        content: String,
        sig: HexKey,
    ): Event? =
        when (kind) {
            ContactListEvent.KIND -> {
                ContactListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdentitiesEvent.KIND -> {
                ExternalIdentitiesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MetadataEvent.KIND -> {
                MetadataEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UserAssertionEvent.KIND -> {
                UserAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EventAssertionEvent.KIND -> {
                EventAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableAssertionEvent.KIND -> {
                AddressableAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ExternalIdAssertionEvent.KIND -> {
                ExternalIdAssertionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAddMemberEvent.KIND -> {
                RelayAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRemoveMemberEvent.KIND -> {
                RelayRemoveMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayMembershipListEvent.KIND -> {
                RelayMembershipListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayRoleEvent.KIND -> {
                RelayRoleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayJoinRequestEvent.KIND -> {
                RelayJoinRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayInviteRequestEvent.KIND -> {
                RelayInviteRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayLeaveRequestEvent.KIND -> {
                RelayLeaveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayDiscoveryEvent.KIND -> {
                RelayDiscoveryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayMonitorEvent.KIND -> {
                RelayMonitorEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ReleaseArtifactSetEvent.KIND -> {
                ReleaseArtifactSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelaySetEvent.KIND -> {
                RelaySetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ReportEvent.KIND -> {
                ReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RootSiteEvent.KIND -> {
                RootSiteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SiteSnapshotEvent.KIND -> {
                SiteSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RepostEvent.KIND -> {
                RepostEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SearchRelayListEvent.KIND -> {
                SearchRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SimpleGroupListEvent.KIND -> {
                SimpleGroupListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SoftwareApplicationEvent.KIND -> {
                SoftwareApplicationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SoftwareAssetEvent.KIND -> {
                SoftwareAssetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StallEvent.KIND -> {
                StallEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UserStatusEvent.KIND -> {
                UserStatusEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TextNoteEvent.KIND -> {
                TextNoteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ThreadEvent.KIND -> {
                ThreadEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TorrentEvent.KIND -> {
                TorrentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TorrentCommentEvent.KIND -> {
                TorrentCommentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TrustedRelayListEvent.KIND -> {
                TrustedRelayListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TrustProviderListEvent.KIND -> {
                TrustProviderListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoCurationSetEvent.KIND -> {
                VideoCurationSetEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableNormalVideoEvent.KIND -> {
                AddressableNormalVideoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AddressableShortVideoEvent.KIND -> {
                AddressableShortVideoEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TextTrackEvent.KIND -> {
                TextTrackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoViewEvent.KIND -> {
                VideoViewEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PushRegistrationEvent.KIND -> {
                PushRegistrationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PushDeregistrationEvent.KIND -> {
                PushDeregistrationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PushPreferencesEvent.KIND -> {
                PushPreferencesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoNormalEvent.KIND -> {
                VideoNormalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VideoShortEvent.KIND -> {
                VideoShortEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VoiceEvent.KIND -> {
                VoiceEvent(id, pubKey, createdAt, tags, content, sig)
            }

            VoiceReplyEvent.KIND -> {
                VoiceReplyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WebBookmarkEvent.KIND -> {
                WebBookmarkEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WikiArticleEvent.KIND -> {
                WikiArticleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ScheduledTaskEvent.KIND -> {
                ScheduledTaskEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MavenReleaseEvent.KIND -> {
                MavenReleaseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MavenSnapshotEvent.KIND -> {
                MavenSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            else -> {
                null
            }
        }

    override fun probe(kind: Int): Event? =
        when (kind) {
            ProductCollectionEvent.KIND -> ProductCollectionEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            ShippingOptionEvent.KIND -> ShippingOptionEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            MostroUserRatingEvent.KIND -> MostroUserRatingEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            MostroInfoEvent.KIND -> MostroInfoEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            MostroDisputeEvent.KIND -> MostroDisputeEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            RoboSatsCoordinatorRatingEvent.KIND -> RoboSatsCoordinatorRatingEvent(PROBE_ID, PROBE_ID, 0L, emptyArray(), "", "")
            else -> null
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // kind 0 -> the profile fields, each in its own role.
                is MetadataEvent -> {
                    val md = event.contactMetaData()
                    if (md == null) {
                        IndexableFields.Profile()
                    } else {
                        IndexableFields.Profile(
                            name = clean(md.name),
                            displayName = clean(md.displayName),
                            about = clean(md.about),
                            nip05 = clean(md.nip05),
                            lud16 = clean(md.lud16),
                            website = clean(md.website),
                        )
                    }
                }

                is LongFormContentEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                is LongFormDraftEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                is WikiArticleEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                // location() and categories() (`t`) close its indexableContent(),
                // and the funnel already carries both roles, so they are not passed.
                is ClassifiedsEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                // Open Markets 30405: the same shape as the products it lists.
                is ProductCollectionEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                // Open Markets 30406: the carrier is how a courier option is looked up, and the
                // pickup `location` already reaches the funnel.
                is ShippingOptionEvent -> {
                    tiers(event, event.title(), event.carrier(), event.content)
                }

                // NIP-15 kinds 30017/30018/30019/30020 -- the marketplace family
                // keeps its name and description inside a JSON `content` blob, so
                // the fallback dropped a stall/product/auction NAME into the body
                // tier, where a title can never reach the title band. Decoding
                // failures still reach the funnel, as they do for the buzz kinds.
                is StallEvent -> {
                    event.stallData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                // ProductEvent.categories() is `t` under another name, so the
                // funnel already carries it in the hashtag role -- passing it
                // again would index the same words twice.
                is ProductEvent -> {
                    event.productData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                is MarketplaceEvent -> {
                    event.marketplaceData()?.let { tiers(event, it.name, it.about, null) } ?: tiers(event, null, null, null)
                }

                is AuctionEvent -> {
                    event.auctionData()?.let { tiers(event, it.name, it.description, null) } ?: tiers(event, null, null, null)
                }

                // The clone URL is as much a repository's public address as its
                // homepage is -- `github.com/owner/repo.git` is how most people
                // would search for it -- so both fill the affiliation role.
                is GitRepositoryEvent -> {
                    tiers(event, listOf(event.name()), listOf(event.description()), event.content, websites = (event.webs() + event.clones()).distinct())
                }

                is GitIssueEvent -> {
                    tiers(event, event.subject(), null, event.content)
                }

                is GitPullRequestEvent -> {
                    tiers(event, event.subject(), null, event.content)
                }

                is CommunityDefinitionEvent -> {
                    tiers(event, listOf(event.name()), listOf(event.description(), event.rules()), event.content)
                }

                // kind 30030 -- `content` is NIP-44 ciphertext (private emoji tags),
                // never indexed; the public shortcodes are keywords beside the description.
                is EmojiPackEvent -> {
                    tiers(event, listOf(event.titleOrName()), listOf(event.description()) + event.publicEmojiCodes(), null)
                }

                // kind 30031 -- the pack's name is the title; its description and every
                // sticker shortcode are what a picker search matches. Never the content.
                is StickerPackEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.description()) + event.stickers().map { it.code }, null)
                }

                is ChannelCreateEvent -> {
                    event.channelInfo().let { tiers(event, it.name, it.about, null) }
                }

                is ChannelMetadataEvent -> {
                    event.channelInfo().let { tiers(event, it.name, it.about, null) }
                }

                // Each image's imeta `alt` describes that picture, so it is the
                // summary tier; location() closes indexableContent() but is the
                // funnel's role already, so it is not passed.
                is PictureEvent -> {
                    tiers(event, listOf(event.title()), event.imageDescriptions(), event.content)
                }

                // NIP-71 chapter (`segment`) titles are headings inside the video:
                // keywords beside the title, like a torrent's file names.
                is RegularVideoEvent -> {
                    tiers(event, listOf(event.title()), event.segmentTitles(), event.content)
                }

                is AddressableVideoEvent -> {
                    tiers(event, listOf(event.title()), event.segmentTitles(), event.content)
                }

                // kind 64 -- a PGN's player/event/site/opening tag pairs are the
                // names a game is found by; its {comments} are the prose. The move
                // text is never indexed (see PgnSearchText).
                is ChessGameEvent -> {
                    event.searchText().let { tiers(event, it.headers, emptyList(), it.comments.joinToString("\n").ifEmpty { null }) }
                }

                // Torrents are searched by FILE NAME above all — index the file
                // list into the secondary tier, trackers as the affiliation URL.
                is TorrentEvent -> {
                    tiers(event, listOf(event.title()), event.files().map { it.fileName }, event.content, websites = event.trackers())
                }

                is ThreadEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is NipTextEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is CalendarCollectionEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is LiveActivitiesClipEvent -> {
                    tiers(event, event.title(), null, event.content)
                }

                is CalendarDateSlotEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                is CalendarTimeSlotEvent -> {
                    tiers(event, event.title(), event.summary(), event.content)
                }

                is LiveActivitiesEvent -> {
                    tiers(event, event.title(), event.summary(), event.content, website = event.streaming())
                }

                // endpoint() is the `streaming` tag -- the same role
                // LiveActivitiesEvent.streaming() fills above.
                is MeetingSpaceEvent -> {
                    tiers(event, event.room(), event.summary(), event.content, website = event.endpoint())
                }

                is MeetingRoomEvent -> {
                    tiers(event, event.title(), event.summary(), null)
                }

                // Code snippets are searched by language/runtime as much as name —
                // fold those keywords into the secondary tier, repo as affiliation.
                is CodeSnippetEvent -> {
                    tiers(
                        event,
                        listOf(event.snippetName()),
                        listOf(event.snippetDescription(), event.language(), event.extension(), event.runtime()),
                        event.content,
                        websites = listOf(event.repo()),
                    )
                }

                is BadgeDefinitionEvent -> {
                    tiers(event, event.name(), event.description(), event.content)
                }

                is SoftwareApplicationEvent -> {
                    tiers(event, listOf(event.name()), listOf(event.summary()), event.content, websites = listOf(event.url(), event.repository()))
                }

                is PodcastEpisodeEvent -> {
                    tiers(event, event.title(), event.description(), event.content)
                }

                is PodcastMetadataEvent -> {
                    tiers(event, listOf(event.title()), listOf(event.description()), null, websites = event.websites())
                }

                is GroupMetadataEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 9002 edits the very metadata kind 39000 publishes, so it
                // splits the same way -- it was the only half of the pair falling
                // through. Its hashtags() is `t`, carried once by the funnel.
                is GroupEditMetadataEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 9007 -- the create carries the same name/about pair (Buzz requires it).
                is CreateGroupEvent -> {
                    tiers(event, event.name(), event.about(), null)
                }

                // kind 39003 -- role names and their descriptions are short keyword-like values.
                is GroupRolesEvent -> {
                    tiers(event, emptyList(), event.roles().flatMap { listOf(it.name, it.description) }, null)
                }

                is InterestSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 30029 -- a mute set's `t` tags are hashtags to MUTE, not its topics, so they skip
                // the hashtag role: a spam list must not be found by searching for the spam it lists.
                is MuteSetEvent -> {
                    markerTaggedTiers(listOf(event.title()), listOf(event.description()), null)
                }

                is StarterPackEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is MediaStarterPackEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is PictureCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is ArticleCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                is VideoCurationSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 30063 -- the body is a NIP-82 release's notes, and nothing for a
                // NIP-51 set (its content may be encrypted private items); the event
                // owns that guard, so both search paths apply the same one.
                is ReleaseArtifactSetEvent -> {
                    tiers(event, event.title(), event.description(), event.searchableReleaseNotes())
                }

                is AppCurationSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is RelaySetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // A web bookmark IS its URL — route it to the affiliation website
                // field so the bookmark is findable by its domain.
                is WebBookmarkEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.url())
                }

                // A site's `source` tag is the URL its files were published
                // from -- the same affiliation role a repo's homepage fills.
                is NamedSiteEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is RootSiteEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is SiteSnapshotEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is RootNappletEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is NappletSnapshotEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                is NamedNappletEvent -> {
                    tiers(event, event.title(), event.description(), null, website = event.source())
                }

                // kind 30382 -- a contact card's petname is a trust provider's
                // NAME for a person, the direct analogue of kind 0's `name`, and
                // its summary is the description beside it. The encrypted half of
                // the card stays out, as it always has: petName()/summary() read
                // the public tag array only, and build() puts both in the NIP-44
                // content, so a card authored by this library has NO public text
                // beyond its topics.
                //
                // topics() is deliberately absent: it is `TopicTag`, which is the
                // `t` tag under another name (same predicate, same array), so the
                // tiers() funnel already carries every topic in the hashtag role.
                // Passing them again would index the same words twice -- which is
                // what the fallback below was doing, since indexableContent()
                // concatenates the topics INTO the body while the funnel added
                // them as hashtags. Whether that role is tokenized or kept as
                // keywords is the backend's call, per IndexableFields.
                is UserAssertionEvent -> {
                    tiers(event, event.petName(), event.summary(), null)
                }

                is FeedDefinitionEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is BookmarkSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is FollowSetEvent -> {
                    tiers(event, event.titleOrName(), event.description(), null)
                }

                is BookmarkListEvent -> {
                    tiers(event, event.titleOrName(), null, null)
                }

                // kind 30008 -- a general badge set's NIP-51 title and description.
                is AcceptedBadgeSetEvent -> {
                    tiers(event, event.title(), event.description(), null)
                }

                // kind 33534 -- a relay role's label is its name; the description explains it.
                is RelayRoleEvent -> {
                    tiers(event, event.label(), event.description(), null)
                }

                is OldBookmarkListEvent -> {
                    tiers(event, event.title(), null, null)
                }

                is ZapGoalEvent -> {
                    tiers(event, null, event.summary(), event.content)
                }

                is HighlightEvent -> {
                    tiers(event, emptyList(), listOf(event.comment(), event.searchableContext()), event.content)
                }

                is FileMetadataEvent -> {
                    tiers(event, null, event.summary(), event.content)
                }

                // kinds 1065/1163 -- summary-only kinds. Their whole searchable
                // text IS a summary, so it belongs in the summary tier, next to
                // kind 1063's, rather than in the body tier the fallback gave it.
                is ChatMessageEncryptedFileHeaderEvent -> {
                    tiers(event, null, event.summary(), null)
                }

                // kind 38383 -- an order is looked up by who is offering it;
                // currency and payment methods are the keywords that qualify it.
                is P2POrderEvent -> {
                    tiers(event, listOf(event.makerName()), listOf(event.currency()) + event.paymentMethods().orEmpty(), null)
                }

                // kind 38385 -- a Mostro instance is looked up by its name; the currencies it
                // trades are the keywords that qualify it, as on an order.
                is MostroInfoEvent -> {
                    tiers(event, listOf(event.instanceName()), event.fiatCurrenciesAccepted().orEmpty(), null)
                }

                // kind 31990 — the app handler's metadata IS a UserMetadata clone,
                // so route it through the kind-0 profile fields: an app's
                // @-handle and site get the same treatment a person's do.
                is AppDefinitionEvent -> {
                    val md = event.appMetaData()
                    if (md == null) {
                        IndexableFields.Profile()
                    } else {
                        IndexableFields.Profile(
                            // Per NIP-24 the deprecated `username` folds into `name`.
                            name = clean(md.name ?: md.username),
                            displayName = clean(md.displayName),
                            about = clean(md.about),
                            nip05 = clean(md.nip05),
                            lud16 = clean(md.lud16),
                            website = clean(md.website),
                        )
                    }
                }

                // kinds 1068/6969 -- the question is the body, the option labels
                // are short answer-like values a searcher matches whole, so they
                // sit in the secondary tier UNJOINED instead of being appended to
                // the body the way indexableContent() has to.
                is PollEvent -> {
                    tiers(event, emptyList(), event.options().map { it.label }, event.content)
                }

                // kind 1985 -- the label values are the keywords of the event;
                // the reasoning, if any, is the body.
                is LabelEvent -> {
                    tiers(event, emptyList(), event.labels().map { it.label }, event.content)
                }

                // kinds 1111/1311 -- body-only kinds whose indexableContent()
                // concatenates the `t` tags INTO the body. The funnel already
                // carries them in the hashtag role, so passing the body alone
                // stops the same words being indexed twice (the UserAssertion
                // reasoning above, applied to the two chat/comment kinds).
                is CommentEvent -> {
                    tiers(event, null, null, event.content)
                }

                is LiveActivitiesChatMessageEvent -> {
                    tiers(event, null, null, event.content)
                }

                // kind 1 LAST among the explicit branches, defensively: a future
                // kind extending the text-note base must hit its own branch first.
                // kind 14 -- a NIP-14 subject names the conversation, the body is the message.
                is ChatMessageEvent -> {
                    tiers(event, event.subject(), null, event.content)
                }

                is TextNoteEvent -> {
                    tiers(event, event.subject(), null, event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val subjectKinds: IntArray =
        intArrayOf(
            LabelEvent.KIND,
            UserAssertionEvent.KIND,
            EventAssertionEvent.KIND,
            AddressableAssertionEvent.KIND,
            FollowSetEvent.KIND,
            StarterPackEvent.KIND,
            MediaStarterPackEvent.KIND,
        )

    override fun subjects(event: Event): SubjectReferences? =
        with(SubjectReferences) {
            when (event.kind) {
                LabelEvent.KIND -> {
                    SubjectReferences(
                        eventIds = event.tags.mapNotNull { canonicalKey(ETag.parseId(it)) },
                        pubKeys = event.tags.mapNotNull { canonicalKey(PTag.parseKey(it)) },
                        addresses = event.tags.mapNotNull { canonicalAddress(ATag.parseAddressId(it)) },
                    )
                }

                // An assertion's `d` must already be exactly a key: a differently spelled `d` is a
                // different address.
                UserAssertionEvent.KIND -> {
                    SubjectReferences(pubKeys = listOfNotNull(event.tags.dTag().takeIf(UserAssertionEvent::isSubjectPubKey)))
                }

                EventAssertionEvent.KIND -> {
                    SubjectReferences(eventIds = listOfNotNull(event.tags.dTag().takeIf(UserAssertionEvent::isSubjectPubKey)))
                }

                AddressableAssertionEvent.KIND -> {
                    SubjectReferences(addresses = listOfNotNull(canonicalAddress(event.tags.dTag())))
                }

                FollowSetEvent.KIND, StarterPackEvent.KIND, MediaStarterPackEvent.KIND -> {
                    SubjectReferences(pubKeys = event.tags.mapNotNull { canonicalKey(PTag.parseKey(it)) })
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = NAMES

    override val jsonCodecs: List<JsonCodec<*>> =
        listOf(
            JsonCodec(Request::class, Nip47RequestKSerializer),
            JsonCodec(Response::class, Nip47ResponseKSerializer),
            JsonCodec(Notification::class, Nip47NotificationKSerializer),
        )

    companion object {
        private const val PROBE_ID = "0"

        private val NAMES: Map<Int, KindName> by lazy {
            mapOf(
                AcceptedBadgeSetEvent.KIND to KindName("Accepted Badge Set", "58"),
                ContactListEvent.KIND to KindName("Follow List", "02"),
                ExternalIdentitiesEvent.KIND to KindName("External Identities", "39"),
                MetadataEvent.KIND to KindName("Profile", "01"),
                AppDefinitionEvent.KIND to KindName("Apps", "89"),
                AppRecommendationEvent.KIND to KindName("App Recommendations", "89"),
                AppSpecificDataEvent.KIND to KindName("User Settings", "78"),
                AgentKeyEvent.KIND to KindName("AI Agent Keys", null),
                ScheduledTaskEvent.KIND to KindName("Scheduled Task", null),
                MavenReleaseEvent.KIND to KindName("Maven Release", null),
                MavenSnapshotEvent.KIND to KindName("Maven Snapshot", null),
                PodcastEpisodeEvent.KIND to KindName("Podcast Episode", "F4"),
                PodcastMetadataEvent.KIND to KindName("Podcast Show", "F4"),
                AuthoredPodcastsEvent.KIND to KindName("Authored Podcasts", "F4"),
                FavoritePodcastsListEvent.KIND to KindName("Favorite Podcasts", "F4"),
                BadgeAwardEvent.KIND to KindName("Badge Awards", "58"),
                BadgeDefinitionEvent.KIND to KindName("Badge Definitions", "58"),
                BlockedRelayListEvent.KIND to KindName("Blocked Relays", "51"),
                BlossomServersEvent.KIND to KindName("Blossom Servers", "B7"),
                NestsServersEvent.KIND to KindName("Nests Servers", "53"),
                BlossomAuthorizationEvent.KIND to KindName("Blossom Auth", "B7"),
                BroadcastRelayListEvent.KIND to KindName("Broadcast Relays", "51"),
                BookmarkListEvent.KIND to KindName("Bookmark List", "51"),
                OldBookmarkListEvent.KIND to KindName("Old Bookmark List", "51"),
                CalendarDateSlotEvent.KIND to KindName("Day Appointment", "52"),
                CalendarCollectionEvent.KIND to KindName("Calendar", "52"),
                CalendarTimeSlotEvent.KIND to KindName("Appointment", "52"),
                CalendarRSVPEvent.KIND to KindName("Appt RSVP", "52"),
                ChessGameEvent.KIND to KindName("Chess Games", "64"),
                JesterEvent.KIND to KindName("Jester Chess", null),
                FavoriteRelayListEvent.KIND to KindName("Favorite Relays", "51"),
                LiveChessGameChallengeEvent.KIND to KindName("Chess Challenges", "64"),
                LiveChessGameAcceptEvent.KIND to KindName("Chess Game Accept", "64"),
                LiveChessMoveEvent.KIND to KindName("Chess Move", "64"),
                LiveChessGameEndEvent.KIND to KindName("Chess Game End", "64"),
                LiveChessDrawOfferEvent.KIND to KindName("Chess Draw Offer", "64"),
                ChannelCreateEvent.KIND to KindName("Channel Definition", "28"),
                ChannelHideMessageEvent.KIND to KindName("Channel Hide Msg", "28"),
                PublicChatListEvent.KIND to KindName("Channel List", "28"),
                ChannelMessageEvent.KIND to KindName("Channel Message", "28"),
                ChannelMetadataEvent.KIND to KindName("Channel Metadata", "28"),
                ChannelMuteUserEvent.KIND to KindName("Channel Mute User", "28"),
                ChatMessageEncryptedFileHeaderEvent.KIND to KindName("DM File", "17"),
                ChatMessageEvent.KIND to KindName("DM Message", "17"),
                DmRelayListEvent.KIND to KindName("DM Relays", "17"),
                ClassifiedsEvent.KIND to KindName("Classifieds", "99"),
                ProductCollectionEvent.KIND to KindName("Product Collection", "99"),
                ShippingOptionEvent.KIND to KindName("Shipping Option", "99"),
                ProductReviewEvent.KIND to KindName("Product Review", "99"),
                CommentEvent.KIND to KindName("Comments", "22"),
                GeocacheListingEvent.KIND to KindName("Geocache", "CC"),
                GeocacheFoundLogEvent.KIND to KindName("Geocache Found Log", "CC"),
                GeocacheVerificationEvent.KIND to KindName("Geocache Verification", "CC"),
                GeocacheCurationListEvent.KIND to KindName("Geocache Curation List", "CC"),
                CommunityDefinitionEvent.KIND to KindName("Community Def", "72"),
                CommunityListEvent.KIND to KindName("Community List", "72"),
                CommunityPostApprovalEvent.KIND to KindName("Community Post", "72"),
                DraftWrapEvent.KIND to KindName("Drafts", "37"),
                EmojiPackEvent.KIND to KindName("Emoji Packs", "30"),
                StickerPackEvent.KIND to KindName("Sticker Packs", null),
                EmojiListEvent.KIND to KindName("Emoji Pack List", "30"),
                FileMetadataEvent.KIND to KindName("File Headers", "94"),
                FileServersEvent.KIND to KindName("File Servers", "96"),
                StarterPackEvent.KIND to KindName("Follow Packs", "51"),
                GenericRepostEvent.KIND to KindName("Reposts (16)", "18"),
                GeohashListEvent.KIND to KindName("Geohash Follows", "51"),
                GitIssueEvent.KIND to KindName("Git Issue", "34"),
                GitPatchEvent.KIND to KindName("Git Patch", "34"),
                GitRepositoryEvent.KIND to KindName("Git Repo", "34"),
                GitReplyEvent.KIND to KindName("Git Reply", "34"),
                GitCoverNoteEvent.KIND to KindName("Git Cover Note", null),
                CiManualTriggerEvent.KIND to KindName("CI Manual Trigger", null),
                CiJobResultEvent.KIND to KindName("CI Job Result", null),
                CiWorkflowResultEvent.KIND to KindName("CI Workflow Result", null),
                CiServiceRequestEvent.KIND to KindName("CI Service Request", null),
                CiServiceStopEvent.KIND to KindName("CI Service Stop", null),
                CiWorkflowProgressEvent.KIND to KindName("CI Workflow Progress", null),
                CiCoordinatorAdvertisementEvent.KIND to KindName("CI Coordinator", null),
                CiRequestReadinessListEvent.KIND to KindName("CI Request Readiness", null),
                CiRepositoryStatusEvent.KIND to KindName("CI Repo Status", null),
                CiSecretUpdateEvent.KIND to KindName("CI Secret Update", null),
                ZapGoalEvent.KIND to KindName("Zap Goals", "75"),
                InterestListEvent.KIND to KindName("Hashtag Follows", "51"),
                HighlightEvent.KIND to KindName("Highlights", "84"),
                IndexerRelayListEvent.KIND to KindName("Index Relay List", "51"),
                BookmarkSetEvent.KIND to KindName("Named Bookmarks", "51"),
                LiveActivitiesChatMessageEvent.KIND to KindName("Live Chats", "53"),
                LiveActivitiesEvent.KIND to KindName("Live Streams", "53"),
                LongFormContentEvent.KIND to KindName("Blogs", "23"),
                LongFormDraftEvent.KIND to KindName("Blog Drafts", "23"),
                MeetingRoomEvent.KIND to KindName("Meeting Room", "53"),
                MeetingRoomPresenceEvent.KIND to KindName("Room Presence", "53"),
                MeetingSpaceEvent.KIND to KindName("Meeting Space", "53"),
                MuteListEvent.KIND to KindName("Mute List", "51"),
                NipTextEvent.KIND to KindName("NIP", null),
                NwcRequestEvent.KIND to KindName("NWC Request", "47"),
                NwcResponseEvent.KIND to KindName("NWC Response", "47"),
                NwcInfoEvent.KIND to KindName("NWC Info", "47"),
                NwcNotificationEvent.KIND to KindName("NWC Notification", "47"),
                NwcNotificationEvent.LEGACY_KIND to KindName("NWC Notification (legacy NIP-04)", "47"),
                DvmStatusEvent.KIND to KindName("DVM Status", "90"),
                DvmContentDiscoveryRequestEvent.KIND to KindName("DVM Content Req", "90"),
                DvmContentDiscoveryResponseEvent.KIND to KindName("DVM Content Resp", "90"),
                DvmUserDiscoveryRequestEvent.KIND to KindName("DVM User Req", "90"),
                DvmUserDiscoveryResponseEvent.KIND to KindName("DVM User Resp", "90"),
                OtsEvent.KIND to KindName("OTS", "03"),
                PaymentTargetsEvent.KIND to KindName("PayTo", null),
                FollowSetEvent.KIND to KindName("People Lists", "51"),
                ProfileBadgesEvent.KIND to KindName("Profile Badges", "58"),
                PictureEvent.KIND to KindName("Pictures", "68"),
                PinListEvent.KIND to KindName("Pins", "51"),
                PnsEvent.KIND to KindName("Private Note Storage", null),
                PollEvent.KIND to KindName("Poll", "88"),
                PollResponseEvent.KIND to KindName("Poll Response", "88"),
                EncryptedDmEvent.KIND to KindName("NIP-04 DMs", "04"),
                PrivateOutboxRelayListEvent.KIND to KindName("Private Relays", "37"),
                ProxyRelayListEvent.KIND to KindName("Proxy Relays", "51"),
                PublicMessageEvent.KIND to KindName("Public Message", "A4"),
                ReactionEvent.KIND to KindName("Reactions", "25"),
                UserAssertionEvent.KIND to KindName("Contact Card", "85"),
                RelayDiscoveryEvent.KIND to KindName("Relay Discovery", "66"),
                RelayMonitorEvent.KIND to KindName("Relay Monitor Announcement", "66"),
                RelaySetEvent.KIND to KindName("Relay Set", "51"),
                ReportEvent.KIND to KindName("Reports", "56"),
                RepostEvent.KIND to KindName("Reposts", "18"),
                SearchRelayListEvent.KIND to KindName("Search Relays", "50"),
                UserStatusEvent.KIND to KindName("User Status", "38"),
                TextNoteEvent.KIND to KindName("Notes", "10"),
                TorrentEvent.KIND to KindName("Torrents", "35"),
                TorrentCommentEvent.KIND to KindName("Torrent Comments", "35"),
                TrustedRelayListEvent.KIND to KindName("Trusted Relays", "51"),
                TrustProviderListEvent.KIND to KindName("Trusted Providers", "85"),
                AddressableNormalVideoEvent.KIND to KindName("Video (Repl)", "71"),
                AddressableShortVideoEvent.KIND to KindName("Shorts (Repl)", "71"),
                VideoNormalEvent.KIND to KindName("Video", "71"),
                VideoShortEvent.KIND to KindName("Shorts", "71"),
                TextTrackEvent.KIND to KindName("Video Subtitles", null),
                VideoViewEvent.KIND to KindName("Video Views", null),
                PushRegistrationEvent.KIND to KindName("Push Registration", null),
                PushDeregistrationEvent.KIND to KindName("Push Deregistration", null),
                PushPreferencesEvent.KIND to KindName("Push Preferences", null),
                VoiceEvent.KIND to KindName("Voice Msg", "A0"),
                VoiceReplyEvent.KIND to KindName("Voice Reply", "A0"),
                WebBookmarkEvent.KIND to KindName("Web Bookmark", "B0"),
                WikiArticleEvent.KIND to KindName("Wiki", "54"),
                WikiMergeRequestEvent.KIND to KindName("Wiki Merge Request", "54"),
                WikiMergeAcceptanceEvent.KIND to KindName("Wiki Merge Accepted", null),
                WikiRedirectEvent.KIND to KindName("Wiki Redirect", "54"),
                ExternalReactionEvent.KIND to KindName("External Reaction", "25"),
                ChatEvent.KIND to KindName("Relay Chat", "C7"),
                ThreadEvent.KIND to KindName("Thread", "7D"),
                AppDataEvent.KIND to KindName("App Data", "78"),
                BidEvent.KIND to KindName("Marketplace Bid", "15"),
                BidConfirmationEvent.KIND to KindName("Bid Confirmation", "15"),
                LiveActivitiesRaidEvent.KIND to KindName("Live Raid", "53"),
                LiveActivitiesClipEvent.KIND to KindName("Live Clip", "53"),
                CodeSnippetEvent.KIND to KindName("Code Snippet", "C0"),
                GitPullRequestEvent.KIND to KindName("Git Pull Request", "34"),
                GitPullRequestUpdateEvent.KIND to KindName("Git PR Update", "34"),
                GitReviewEvent.KIND to KindName("Git Review", "34"),
                LabelEvent.KIND to KindName("Label", "32"),
                SoftwareAssetEvent.KIND to KindName("Software Asset", "82"),
                DvmTextExtractionRequestEvent.KIND to KindName("DVM Text Extraction Req", "90"),
                DvmSummarizationRequestEvent.KIND to KindName("DVM Summarization Req", "90"),
                DvmTranslationRequestEvent.KIND to KindName("DVM Translation Req", "90"),
                DvmTextGenerationRequestEvent.KIND to KindName("DVM Text Generation Req", "90"),
                DvmImageGenerationRequestEvent.KIND to KindName("DVM Image Generation Req", "90"),
                NappletSnapshotEvent.KIND to KindName("Napplet Snapshot", "5D"),
                SiteSnapshotEvent.KIND to KindName("Website Snapshot", "5A"),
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
                RelayAddMemberEvent.KIND to KindName("Relay Add Member", "43"),
                RelayRemoveMemberEvent.KIND to KindName("Relay Remove Member", "43"),
                OnchainZapEvent.KIND to KindName("Onchain Zap", "BC"),
                Bolt12ZapEvent.KIND to KindName("Bolt12 Zap", "B1"),
                Bolt12OfferListEvent.KIND to KindName("Bolt12 Offers", "B1"),
                GroupPutUserEvent.KIND to KindName("Group Put User", "29"),
                GroupRemoveUserEvent.KIND to KindName("Group Remove User", "29"),
                GroupEditMetadataEvent.KIND to KindName("Group Edit Metadata", "29"),
                GroupDeleteEventEvent.KIND to KindName("Group Delete Event", "29"),
                CreateGroupEvent.KIND to KindName("Group Create", "29"),
                DeleteGroupEvent.KIND to KindName("Group Delete", "29"),
                GroupCreateInviteEvent.KIND to KindName("Group Create Invite", "29"),
                GroupJoinRequestEvent.KIND to KindName("Group Join Request", "29"),
                GroupLeaveRequestEvent.KIND to KindName("Group Leave Request", "29"),
                SimpleGroupListEvent.KIND to KindName("Group List", "51"),
                GitAuthorListEvent.KIND to KindName("Git Authors", "51"),
                GitRepositoryListEvent.KIND to KindName("Git Repos", "51"),
                MediaFollowListEvent.KIND to KindName("Media Follows", "51"),
                FavoriteAlgoFeedsListEvent.KIND to KindName("Favorite Feeds", "51"),
                FavoriteFollowSetsListEvent.KIND to KindName("Favorite Follow Sets", "51"),
                SubscribedMuteSetsListEvent.KIND to KindName("Subscribed Mute Sets", "51"),
                GoodWikiAuthorListEvent.KIND to KindName("Wiki Authors", "51"),
                GoodWikiRelayListEvent.KIND to KindName("Wiki Relays", "51"),
                UserGraspListEvent.KIND to KindName("GRASP Servers", "34"),
                RelayMembershipListEvent.KIND to KindName("Relay Memberships", "43"),
                RelayRoleEvent.KIND to KindName("Relay Role", "43"),
                RootSiteEvent.KIND to KindName("Website Root", "5A"),
                RootNappletEvent.KIND to KindName("Napplet Root", "5D"),
                CallOfferEvent.KIND to KindName("Call Offer", "AC"),
                CallAnswerEvent.KIND to KindName("Call Answer", "AC"),
                CallIceCandidateEvent.KIND to KindName("Call ICE Candidate", "AC"),
                CallHangupEvent.KIND to KindName("Call Hangup", "AC"),
                CallRejectEvent.KIND to KindName("Call Reject", "AC"),
                CallRenegotiateEvent.KIND to KindName("Call Renegotiate", "AC"),
                RelayJoinRequestEvent.KIND to KindName("Relay Join Request", "43"),
                RelayInviteRequestEvent.KIND to KindName("Relay Invite Request", "43"),
                RelayLeaveRequestEvent.KIND to KindName("Relay Leave Request", "43"),
                ArticleCurationSetEvent.KIND to KindName("Article Sets", "51"),
                VideoCurationSetEvent.KIND to KindName("Video Sets", "51"),
                PictureCurationSetEvent.KIND to KindName("Picture Sets", "51"),
                KindMuteSetEvent.KIND to KindName("Kind Mute Sets", "51"),
                MuteSetEvent.KIND to KindName("Mute Sets", "51"),
                InterestSetEvent.KIND to KindName("Interest Sets", "51"),
                StallEvent.KIND to KindName("Marketplace Stall", "15"),
                ProductEvent.KIND to KindName("Marketplace Product", "15"),
                MarketplaceEvent.KIND to KindName("Marketplace", "15"),
                AuctionEvent.KIND to KindName("Marketplace Auction", "15"),
                ReleaseArtifactSetEvent.KIND to KindName("Release Artifacts", "51"),
                AppCurationSetEvent.KIND to KindName("App Sets", "51"),
                EventAssertionEvent.KIND to KindName("Event Assertion", "85"),
                AddressableAssertionEvent.KIND to KindName("Addressable Assertion", "85"),
                ExternalIdAssertionEvent.KIND to KindName("External ID Assertion", "85"),
                GitRepositoryStateEvent.KIND to KindName("Git Repo State", "34"),
                FeedDefinitionEvent.KIND to KindName("Feed Definition", null),
                SoftwareApplicationEvent.KIND to KindName("Software Application", "82"),
                CommunityRulesEvent.KIND to KindName("Community Rules", "72"),
                NamedSiteEvent.KIND to KindName("Website", "5A"),
                NamedNappletEvent.KIND to KindName("Napplet", "5D"),
                P2POrderEvent.KIND to KindName("P2P Order", "69"),
                MostroUserRatingEvent.KIND to KindName("Mostro User Rating", null),
                MostroInfoEvent.KIND to KindName("Mostro Instance Info", null),
                MostroDisputeEvent.KIND to KindName("Mostro Dispute", null),
                MostroDevFeePaymentEvent.KIND to KindName("Mostro Dev Fee Payment", null),
                RoboSatsCoordinatorRatingEvent.KIND to KindName("RoboSats Coordinator Rating", null),
                GroupMetadataEvent.KIND to KindName("Group Metadata", "29"),
                GroupAdminsEvent.KIND to KindName("Group Admins", "29"),
                GroupMembersEvent.KIND to KindName("Group Members", "29"),
                GroupRolesEvent.KIND to KindName("Group Roles", "29"),
                GroupParticipantsEvent.KIND to KindName("Group Participants", "29"),
                MediaStarterPackEvent.KIND to KindName("Media Starter Pack", "51"),
                Bolt12ZapIntentEvent.KIND to KindName("BOLT12 Zap Intent", null),
                GitStatusOpenEvent.KIND to KindName("Git Status Open", "34"),
                GitStatusAppliedEvent.KIND to KindName("Git Status Applied", "34"),
                GitStatusClosedEvent.KIND to KindName("Git Status Closed", "34"),
                GitStatusDraftEvent.KIND to KindName("Git Status Draft", "34"),
                GroupUpdatePinListEvent.KIND to KindName("Group Update Pin List", "29"),
                DvmHeartbeatEvent.KIND to KindName("DVM Heartbeat", "90"),
                GroupPinnedEvent.KIND to KindName("Group Pinned", "29"),
            )
        }
    }
}
