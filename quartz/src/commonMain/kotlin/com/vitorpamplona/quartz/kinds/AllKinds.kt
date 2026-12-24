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

import com.vitorpamplona.quartz.buzz.aeEngrams.BuzzAeEngramsKindModule
import com.vitorpamplona.quartz.buzz.agentProfiles.BuzzAgentProfilesKindModule
import com.vitorpamplona.quartz.buzz.amTurnMetrics.BuzzAmTurnMetricsKindModule
import com.vitorpamplona.quartz.buzz.aoObserver.BuzzAoObserverKindModule
import com.vitorpamplona.quartz.buzz.apPersonas.BuzzApPersonasKindModule
import com.vitorpamplona.quartz.buzz.arArtifacts.BuzzArArtifactsKindModule
import com.vitorpamplona.quartz.buzz.audit.BuzzAuditKindModule
import com.vitorpamplona.quartz.buzz.cwChannelWindow.BuzzCwChannelWindowKindModule
import com.vitorpamplona.quartz.buzz.dm.BuzzDmKindModule
import com.vitorpamplona.quartz.buzz.dvDmVisibility.BuzzDvDmVisibilityKindModule
import com.vitorpamplona.quartz.buzz.erReminders.BuzzErRemindersKindModule
import com.vitorpamplona.quartz.buzz.forum.BuzzForumKindModule
import com.vitorpamplona.quartz.buzz.huddles.BuzzHuddlesKindModule
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.BuzzIaIdentityArchivalKindModule
import com.vitorpamplona.quartz.buzz.jobs.BuzzJobsKindModule
import com.vitorpamplona.quartz.buzz.managedAgents.BuzzManagedAgentsKindModule
import com.vitorpamplona.quartz.buzz.moderation.BuzzModerationKindModule
import com.vitorpamplona.quartz.buzz.mpProjects.BuzzMpProjectsKindModule
import com.vitorpamplona.quartz.buzz.notifications.BuzzNotificationsKindModule
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.BuzzOaAgentRoleGrantsKindModule
import com.vitorpamplona.quartz.buzz.pairing.BuzzPairingKindModule
import com.vitorpamplona.quartz.buzz.plPushLease.BuzzPlPushLeaseKindModule
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.BuzzPmPinnedMessagesKindModule
import com.vitorpamplona.quartz.buzz.presence.BuzzPresenceKindModule
import com.vitorpamplona.quartz.buzz.relayAdmin.BuzzRelayAdminKindModule
import com.vitorpamplona.quartz.buzz.slSendLater.BuzzSlSendLaterKindModule
import com.vitorpamplona.quartz.buzz.stream.BuzzStreamKindModule
import com.vitorpamplona.quartz.buzz.teamCatalog.BuzzTeamCatalogKindModule
import com.vitorpamplona.quartz.buzz.teams.BuzzTeamsKindModule
import com.vitorpamplona.quartz.buzz.workflow.BuzzWorkflowKindModule
import com.vitorpamplona.quartz.buzz.wpWorkspaceProfile.BuzzWpWorkspaceProfileKindModule
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCord02CommunityKindModule
import com.vitorpamplona.quartz.concord.cord03Channels.ConcordCord03ChannelsKindModule
import com.vitorpamplona.quartz.concord.cord04Roles.ConcordCord04RolesKindModule
import com.vitorpamplona.quartz.concord.cord05Invites.ConcordCord05InvitesKindModule
import com.vitorpamplona.quartz.contextvm.cep06Announcements.ContextvmCep06AnnouncementsKindModule
import com.vitorpamplona.quartz.cyberspace.CyberspaceKindModule
import com.vitorpamplona.quartz.drss.DrssKindModule
import com.vitorpamplona.quartz.experimental.agora.ExperimentalAgoraKindModule
import com.vitorpamplona.quartz.experimental.attestations.ExperimentalAttestationsKindModule
import com.vitorpamplona.quartz.experimental.audio.ExperimentalAudioKindModule
import com.vitorpamplona.quartz.experimental.ballots.ExperimentalBallotsKindModule
import com.vitorpamplona.quartz.experimental.birdstar.ExperimentalBirdstarKindModule
import com.vitorpamplona.quartz.experimental.bitchat.ExperimentalBitchatKindModule
import com.vitorpamplona.quartz.experimental.citations.ExperimentalCitationsKindModule
import com.vitorpamplona.quartz.experimental.clink.ExperimentalClinkKindModule
import com.vitorpamplona.quartz.experimental.decentralizedLists.ExperimentalDecentralizedListsKindModule
import com.vitorpamplona.quartz.experimental.decoupling.ExperimentalDecouplingKindModule
import com.vitorpamplona.quartz.experimental.edits.ExperimentalEditsKindModule
import com.vitorpamplona.quartz.experimental.ephemChat.ExperimentalEphemChatKindModule
import com.vitorpamplona.quartz.experimental.fitness.ExperimentalFitnessKindModule
import com.vitorpamplona.quartz.experimental.interactiveStories.ExperimentalInteractiveStoriesKindModule
import com.vitorpamplona.quartz.experimental.kanban.ExperimentalKanbanKindModule
import com.vitorpamplona.quartz.experimental.library.ExperimentalLibraryKindModule
import com.vitorpamplona.quartz.experimental.medical.ExperimentalMedicalKindModule
import com.vitorpamplona.quartz.experimental.music.ExperimentalMusicKindModule
import com.vitorpamplona.quartz.experimental.nests.ExperimentalNestsKindModule
import com.vitorpamplona.quartz.experimental.nip82SoftwareApps.ExperimentalNip82SoftwareAppsKindModule
import com.vitorpamplona.quartz.experimental.nip95.ExperimentalNip95KindModule
import com.vitorpamplona.quartz.experimental.nipsOnNostr.ExperimentalNipsOnNostrKindModule
import com.vitorpamplona.quartz.experimental.nns.ExperimentalNnsKindModule
import com.vitorpamplona.quartz.experimental.notifications.ExperimentalNotificationsKindModule
import com.vitorpamplona.quartz.experimental.postingStreak.ExperimentalPostingStreakKindModule
import com.vitorpamplona.quartz.experimental.predictionMarkets.ExperimentalPredictionMarketsKindModule
import com.vitorpamplona.quartz.experimental.pressstr.ExperimentalPressstrKindModule
import com.vitorpamplona.quartz.experimental.profileGallery.ExperimentalProfileGalleryKindModule
import com.vitorpamplona.quartz.experimental.profileTheme.ExperimentalProfileThemeKindModule
import com.vitorpamplona.quartz.experimental.ps1saves.ExperimentalPs1savesKindModule
import com.vitorpamplona.quartz.experimental.publications.ExperimentalPublicationsKindModule
import com.vitorpamplona.quartz.experimental.ratings.ExperimentalRatingsKindModule
import com.vitorpamplona.quartz.experimental.roadstr.ExperimentalRoadstrKindModule
import com.vitorpamplona.quartz.experimental.topEight.ExperimentalTopEightKindModule
import com.vitorpamplona.quartz.experimental.trustedLists.ExperimentalTrustedListsKindModule
import com.vitorpamplona.quartz.experimental.videoCollaboration.ExperimentalVideoCollaborationKindModule
import com.vitorpamplona.quartz.experimental.walletScrutiny.ExperimentalWalletScrutinyKindModule
import com.vitorpamplona.quartz.experimental.zapPolls.ExperimentalZapPollsKindModule
import com.vitorpamplona.quartz.experimental.zapstore.ExperimentalZapstoreKindModule
import com.vitorpamplona.quartz.feedDefinition.FeedDefinitionKindModule
import com.vitorpamplona.quartz.llamagarden.LlamagardenKindModule
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.MarmotMip00KeyPackagesKindModule
import com.vitorpamplona.quartz.marmot.mip02Welcome.MarmotMip02WelcomeKindModule
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.MarmotMip03GroupMessagesKindModule
import com.vitorpamplona.quartz.marmot.mip05PushNotifications.MarmotMip05PushNotificationsKindModule
import com.vitorpamplona.quartz.nip01Core.Nip01CoreKindModule
import com.vitorpamplona.quartz.nip02FollowList.Nip02FollowListKindModule
import com.vitorpamplona.quartz.nip03Timestamp.Nip03TimestampKindModule
import com.vitorpamplona.quartz.nip04Dm.Nip04DmKindModule
import com.vitorpamplona.quartz.nip09Deletions.Nip09DeletionsKindModule
import com.vitorpamplona.quartz.nip10Notes.Nip10NotesKindModule
import com.vitorpamplona.quartz.nip15Marketplace.Nip15MarketplaceKindModule
import com.vitorpamplona.quartz.nip17Dm.Nip17DmKindModule
import com.vitorpamplona.quartz.nip18Reposts.Nip18RepostsKindModule
import com.vitorpamplona.quartz.nip22Comments.Nip22CommentsKindModule
import com.vitorpamplona.quartz.nip23LongContent.Nip23LongContentKindModule
import com.vitorpamplona.quartz.nip25Reactions.Nip25ReactionsKindModule
import com.vitorpamplona.quartz.nip28PublicChat.Nip28PublicChatKindModule
import com.vitorpamplona.quartz.nip29RelayGroups.Nip29RelayGroupsKindModule
import com.vitorpamplona.quartz.nip30CustomEmoji.Nip30CustomEmojiKindModule
import com.vitorpamplona.quartz.nip32Labeling.Nip32LabelingKindModule
import com.vitorpamplona.quartz.nip34Git.Nip34GitKindModule
import com.vitorpamplona.quartz.nip35Torrents.Nip35TorrentsKindModule
import com.vitorpamplona.quartz.nip37Drafts.Nip37DraftsKindModule
import com.vitorpamplona.quartz.nip38UserStatus.Nip38UserStatusKindModule
import com.vitorpamplona.quartz.nip39ExtIdentities.Nip39ExtIdentitiesKindModule
import com.vitorpamplona.quartz.nip42RelayAuth.Nip42RelayAuthKindModule
import com.vitorpamplona.quartz.nip43RelayMembers.Nip43RelayMembersKindModule
import com.vitorpamplona.quartz.nip46RemoteSigner.Nip46RemoteSignerKindModule
import com.vitorpamplona.quartz.nip47WalletConnect.Nip47WalletConnectKindModule
import com.vitorpamplona.quartz.nip50Search.Nip50SearchKindModule
import com.vitorpamplona.quartz.nip51Lists.Nip51ListsKindModule
import com.vitorpamplona.quartz.nip52Calendar.Nip52CalendarKindModule
import com.vitorpamplona.quartz.nip53LiveActivities.Nip53LiveActivitiesKindModule
import com.vitorpamplona.quartz.nip54Wiki.Nip54WikiKindModule
import com.vitorpamplona.quartz.nip56Reports.Nip56ReportsKindModule
import com.vitorpamplona.quartz.nip57Zaps.Nip57ZapsKindModule
import com.vitorpamplona.quartz.nip58Badges.Nip58BadgesKindModule
import com.vitorpamplona.quartz.nip59Giftwrap.Nip59GiftwrapKindModule
import com.vitorpamplona.quartz.nip5aStaticWebsites.Nip5aStaticWebsitesKindModule
import com.vitorpamplona.quartz.nip5dNapplets.Nip5dNappletsKindModule
import com.vitorpamplona.quartz.nip60Cashu.Nip60CashuKindModule
import com.vitorpamplona.quartz.nip61Nutzaps.Nip61NutzapsKindModule
import com.vitorpamplona.quartz.nip62RequestToVanish.Nip62RequestToVanishKindModule
import com.vitorpamplona.quartz.nip64Chess.Nip64ChessKindModule
import com.vitorpamplona.quartz.nip65RelayList.Nip65RelayListKindModule
import com.vitorpamplona.quartz.nip66RelayMonitor.Nip66RelayMonitorKindModule
import com.vitorpamplona.quartz.nip68Picture.Nip68PictureKindModule
import com.vitorpamplona.quartz.nip69P2pOrderEvents.Nip69P2pOrderEventsKindModule
import com.vitorpamplona.quartz.nip71Video.Nip71VideoKindModule
import com.vitorpamplona.quartz.nip72ModCommunities.Nip72ModCommunitiesKindModule
import com.vitorpamplona.quartz.nip75ZapGoals.Nip75ZapGoalsKindModule
import com.vitorpamplona.quartz.nip78AppData.Nip78AppDataKindModule
import com.vitorpamplona.quartz.nip7DThreads.Nip7DThreadsKindModule
import com.vitorpamplona.quartz.nip84Highlights.Nip84HighlightsKindModule
import com.vitorpamplona.quartz.nip85TrustedAssertions.Nip85TrustedAssertionsKindModule
import com.vitorpamplona.quartz.nip87Ecash.Nip87EcashKindModule
import com.vitorpamplona.quartz.nip88Polls.Nip88PollsKindModule
import com.vitorpamplona.quartz.nip89AppHandlers.Nip89AppHandlersKindModule
import com.vitorpamplona.quartz.nip90Dvms.Nip90DvmsKindModule
import com.vitorpamplona.quartz.nip94FileMetadata.Nip94FileMetadataKindModule
import com.vitorpamplona.quartz.nip96FileStorage.Nip96FileStorageKindModule
import com.vitorpamplona.quartz.nip98HttpAuth.Nip98HttpAuthKindModule
import com.vitorpamplona.quartz.nip99Classifieds.Nip99ClassifiedsKindModule
import com.vitorpamplona.quartz.nipA0VoiceMessages.NipA0VoiceMessagesKindModule
import com.vitorpamplona.quartz.nipA3PaymentTargets.NipA3PaymentTargetsKindModule
import com.vitorpamplona.quartz.nipA4PublicMessages.NipA4PublicMessagesKindModule
import com.vitorpamplona.quartz.nipACWebRtcCalls.NipACWebRtcCallsKindModule
import com.vitorpamplona.quartz.nipB0WebBookmarks.NipB0WebBookmarksKindModule
import com.vitorpamplona.quartz.nipB1Bolt12Zaps.NipB1Bolt12ZapsKindModule
import com.vitorpamplona.quartz.nipB7Blossom.NipB7BlossomKindModule
import com.vitorpamplona.quartz.nipBCOnchainZaps.NipBCOnchainZapsKindModule
import com.vitorpamplona.quartz.nipC0CodeSnippets.NipC0CodeSnippetsKindModule
import com.vitorpamplona.quartz.nipC7Chats.NipC7ChatsKindModule
import com.vitorpamplona.quartz.nipCCGeocaching.NipCCGeocachingKindModule
import com.vitorpamplona.quartz.nipCDSlashCommands.NipCDSlashCommandsKindModule
import com.vitorpamplona.quartz.nipF4Podcasts.NipF4PodcastsKindModule
import com.vitorpamplona.quartz.nipFAAgentKeys.NipFAAgentKeysKindModule
import com.vitorpamplona.quartz.nipFBScheduledTasks.NipFBScheduledTasksKindModule
import com.vitorpamplona.quartz.nipFCMavenRepositories.NipFCMavenRepositoriesKindModule
import com.vitorpamplona.quartz.nipXXPodcasting20.NipXXPodcasting20KindModule
import com.vitorpamplona.quartz.nipXXPrivateNoteStorage.NipXXPrivateNoteStorageKindModule
import com.vitorpamplona.quartz.nipXXPushNotifications.NipXXPushNotificationsKindModule
import com.vitorpamplona.quartz.openagents.nipCapCapabilities.OpenagentsNipCapCapabilitiesKindModule
import com.vitorpamplona.quartz.openagents.nipExtExtensions.OpenagentsNipExtExtensionsKindModule
import com.vitorpamplona.quartz.openfumes.OpenfumesKindModule
import com.vitorpamplona.quartz.routstr.RoutstrKindModule

/**
 * Every [KindModule] Quartz ships, one per protocol package with event kinds, in package order:
 * what [KindRegistry] installs unless the app opts out ([KindAutoInstall.installsAllKinds]).
 * `KindRegistryTest` checks that no two own the same kind and that every class `EventFactory`
 * can build comes from one of them.
 *
 * Nothing else in Quartz names these modules, so once an app's R8 rules fold the default install
 * away, this list, and every module the app does not install itself, is dropped.
 */
object AllKinds {
    /** Every module, in package order. A plain list, built without `listOf`, so setup loads no stdlib collection facade. */
    val modules: List<KindModule> =
        ArrayList<KindModule>(165).apply {
            add(BuzzAeEngramsKindModule)
            add(BuzzAgentProfilesKindModule)
            add(BuzzAmTurnMetricsKindModule)
            add(BuzzAoObserverKindModule)
            add(BuzzApPersonasKindModule)
            add(BuzzArArtifactsKindModule)
            add(BuzzAuditKindModule)
            add(BuzzCwChannelWindowKindModule)
            add(BuzzDmKindModule)
            add(BuzzDvDmVisibilityKindModule)
            add(BuzzErRemindersKindModule)
            add(BuzzForumKindModule)
            add(BuzzHuddlesKindModule)
            add(BuzzIaIdentityArchivalKindModule)
            add(BuzzJobsKindModule)
            add(BuzzManagedAgentsKindModule)
            add(BuzzModerationKindModule)
            add(BuzzMpProjectsKindModule)
            add(BuzzNotificationsKindModule)
            add(BuzzOaAgentRoleGrantsKindModule)
            add(BuzzPairingKindModule)
            add(BuzzPlPushLeaseKindModule)
            add(BuzzPmPinnedMessagesKindModule)
            add(BuzzPresenceKindModule)
            add(BuzzRelayAdminKindModule)
            add(BuzzSlSendLaterKindModule)
            add(BuzzStreamKindModule)
            add(BuzzTeamCatalogKindModule)
            add(BuzzTeamsKindModule)
            add(BuzzWorkflowKindModule)
            add(BuzzWpWorkspaceProfileKindModule)
            add(ConcordCord02CommunityKindModule)
            add(ConcordCord03ChannelsKindModule)
            add(ConcordCord04RolesKindModule)
            add(ConcordCord05InvitesKindModule)
            add(ContextvmCep06AnnouncementsKindModule)
            add(CyberspaceKindModule)
            add(DrssKindModule)
            add(ExperimentalAgoraKindModule)
            add(ExperimentalAttestationsKindModule)
            add(ExperimentalAudioKindModule)
            add(ExperimentalBallotsKindModule)
            add(ExperimentalBirdstarKindModule)
            add(ExperimentalBitchatKindModule)
            add(ExperimentalCitationsKindModule)
            add(ExperimentalClinkKindModule)
            add(ExperimentalDecentralizedListsKindModule)
            add(ExperimentalDecouplingKindModule)
            add(ExperimentalEditsKindModule)
            add(ExperimentalEphemChatKindModule)
            add(ExperimentalFitnessKindModule)
            add(ExperimentalInteractiveStoriesKindModule)
            add(ExperimentalKanbanKindModule)
            add(ExperimentalLibraryKindModule)
            add(ExperimentalMedicalKindModule)
            add(ExperimentalMusicKindModule)
            add(ExperimentalNestsKindModule)
            add(ExperimentalNip82SoftwareAppsKindModule)
            add(ExperimentalNip95KindModule)
            add(ExperimentalNipsOnNostrKindModule)
            add(ExperimentalNnsKindModule)
            add(ExperimentalNotificationsKindModule)
            add(ExperimentalPostingStreakKindModule)
            add(ExperimentalPredictionMarketsKindModule)
            add(ExperimentalPressstrKindModule)
            add(ExperimentalProfileGalleryKindModule)
            add(ExperimentalProfileThemeKindModule)
            add(ExperimentalPs1savesKindModule)
            add(ExperimentalPublicationsKindModule)
            add(ExperimentalRatingsKindModule)
            add(ExperimentalRoadstrKindModule)
            add(ExperimentalTopEightKindModule)
            add(ExperimentalTrustedListsKindModule)
            add(ExperimentalVideoCollaborationKindModule)
            add(ExperimentalWalletScrutinyKindModule)
            add(ExperimentalZapPollsKindModule)
            add(ExperimentalZapstoreKindModule)
            add(FeedDefinitionKindModule)
            add(LlamagardenKindModule)
            add(MarmotMip00KeyPackagesKindModule)
            add(MarmotMip02WelcomeKindModule)
            add(MarmotMip03GroupMessagesKindModule)
            add(MarmotMip05PushNotificationsKindModule)
            add(Nip01CoreKindModule)
            add(Nip02FollowListKindModule)
            add(Nip03TimestampKindModule)
            add(Nip04DmKindModule)
            add(Nip09DeletionsKindModule)
            add(Nip10NotesKindModule)
            add(Nip15MarketplaceKindModule)
            add(Nip17DmKindModule)
            add(Nip18RepostsKindModule)
            add(Nip22CommentsKindModule)
            add(Nip23LongContentKindModule)
            add(Nip25ReactionsKindModule)
            add(Nip28PublicChatKindModule)
            add(Nip29RelayGroupsKindModule)
            add(Nip30CustomEmojiKindModule)
            add(Nip32LabelingKindModule)
            add(Nip34GitKindModule)
            add(Nip35TorrentsKindModule)
            add(Nip37DraftsKindModule)
            add(Nip38UserStatusKindModule)
            add(Nip39ExtIdentitiesKindModule)
            add(Nip42RelayAuthKindModule)
            add(Nip43RelayMembersKindModule)
            add(Nip46RemoteSignerKindModule)
            add(Nip47WalletConnectKindModule)
            add(Nip50SearchKindModule)
            add(Nip51ListsKindModule)
            add(Nip52CalendarKindModule)
            add(Nip53LiveActivitiesKindModule)
            add(Nip54WikiKindModule)
            add(Nip56ReportsKindModule)
            add(Nip57ZapsKindModule)
            add(Nip58BadgesKindModule)
            add(Nip59GiftwrapKindModule)
            add(Nip5aStaticWebsitesKindModule)
            add(Nip5dNappletsKindModule)
            add(Nip60CashuKindModule)
            add(Nip61NutzapsKindModule)
            add(Nip62RequestToVanishKindModule)
            add(Nip64ChessKindModule)
            add(Nip65RelayListKindModule)
            add(Nip66RelayMonitorKindModule)
            add(Nip68PictureKindModule)
            add(Nip69P2pOrderEventsKindModule)
            add(Nip71VideoKindModule)
            add(Nip72ModCommunitiesKindModule)
            add(Nip75ZapGoalsKindModule)
            add(Nip78AppDataKindModule)
            add(Nip7DThreadsKindModule)
            add(Nip84HighlightsKindModule)
            add(Nip85TrustedAssertionsKindModule)
            add(Nip87EcashKindModule)
            add(Nip88PollsKindModule)
            add(Nip89AppHandlersKindModule)
            add(Nip90DvmsKindModule)
            add(Nip94FileMetadataKindModule)
            add(Nip96FileStorageKindModule)
            add(Nip98HttpAuthKindModule)
            add(Nip99ClassifiedsKindModule)
            add(NipA0VoiceMessagesKindModule)
            add(NipA3PaymentTargetsKindModule)
            add(NipA4PublicMessagesKindModule)
            add(NipACWebRtcCallsKindModule)
            add(NipB0WebBookmarksKindModule)
            add(NipB1Bolt12ZapsKindModule)
            add(NipB7BlossomKindModule)
            add(NipBCOnchainZapsKindModule)
            add(NipC0CodeSnippetsKindModule)
            add(NipC7ChatsKindModule)
            add(NipCCGeocachingKindModule)
            add(NipCDSlashCommandsKindModule)
            add(NipF4PodcastsKindModule)
            add(NipFAAgentKeysKindModule)
            add(NipFBScheduledTasksKindModule)
            add(NipFCMavenRepositoriesKindModule)
            add(NipXXPodcasting20KindModule)
            add(NipXXPrivateNoteStorageKindModule)
            add(NipXXPushNotificationsKindModule)
            add(OpenagentsNipCapCapabilitiesKindModule)
            add(OpenagentsNipExtExtensionsKindModule)
            add(OpenfumesKindModule)
            add(RoutstrKindModule)
        }
}
