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

import com.vitorpamplona.quartz.buzz.aeEngrams.EngramEvent
import com.vitorpamplona.quartz.buzz.agentProfiles.AgentProfileEvent
import com.vitorpamplona.quartz.buzz.amTurnMetrics.AgentTurnMetricEvent
import com.vitorpamplona.quartz.buzz.aoObserver.ObserverFrameEvent
import com.vitorpamplona.quartz.buzz.apPersonas.PersonaEvent
import com.vitorpamplona.quartz.buzz.arArtifacts.ArtifactEvent
import com.vitorpamplona.quartz.buzz.arArtifacts.ArtifactRemovalEvent
import com.vitorpamplona.quartz.buzz.audit.AuditEntryEvent
import com.vitorpamplona.quartz.buzz.cwChannelWindow.ThreadSummaryEvent
import com.vitorpamplona.quartz.buzz.cwChannelWindow.ThreadWindowBoundsEvent
import com.vitorpamplona.quartz.buzz.cwChannelWindow.WindowBoundsEvent
import com.vitorpamplona.quartz.buzz.dm.DmAddMemberEvent
import com.vitorpamplona.quartz.buzz.dm.DmCreatedEvent
import com.vitorpamplona.quartz.buzz.dm.DmHideEvent
import com.vitorpamplona.quartz.buzz.dm.DmOpenEvent
import com.vitorpamplona.quartz.buzz.dvDmVisibility.DmVisibilityEvent
import com.vitorpamplona.quartz.buzz.erReminders.EventReminderEvent
import com.vitorpamplona.quartz.buzz.forum.ForumCommentEvent
import com.vitorpamplona.quartz.buzz.forum.ForumPostEvent
import com.vitorpamplona.quartz.buzz.forum.ForumVoteEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleEndedEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleGuidelinesEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleLivenessEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleParticipantJoinedEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleParticipantLeftEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleReactionEvent
import com.vitorpamplona.quartz.buzz.huddles.HuddleStartedEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchiveRequestEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchivedIdentitiesListEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.ArchivedIdentityEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.UnarchiveRequestEvent
import com.vitorpamplona.quartz.buzz.iaIdentityArchival.UnarchivedIdentityEvent
import com.vitorpamplona.quartz.buzz.jobs.JobAcceptedEvent
import com.vitorpamplona.quartz.buzz.jobs.JobCancelEvent
import com.vitorpamplona.quartz.buzz.jobs.JobErrorEvent
import com.vitorpamplona.quartz.buzz.jobs.JobProgressEvent
import com.vitorpamplona.quartz.buzz.jobs.JobRequestEvent
import com.vitorpamplona.quartz.buzz.jobs.JobResultEvent
import com.vitorpamplona.quartz.buzz.managedAgents.ManagedAgentEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationBanEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationResolveReportEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationTimeoutEvent
import com.vitorpamplona.quartz.buzz.moderation.ModerationUntimeoutEvent
import com.vitorpamplona.quartz.buzz.moderation.ProductFeedbackEvent
import com.vitorpamplona.quartz.buzz.mpProjects.ProjectEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberAddedNotificationEvent
import com.vitorpamplona.quartz.buzz.notifications.MemberRemovedNotificationEvent
import com.vitorpamplona.quartz.buzz.oaAgentRoleGrants.AgentRoleGrantEvent
import com.vitorpamplona.quartz.buzz.pairing.PairingEvent
import com.vitorpamplona.quartz.buzz.plPushLease.PushLeaseEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.ChannelPinsEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.PinMessageEvent
import com.vitorpamplona.quartz.buzz.pmPinnedMessages.UnpinMessageEvent
import com.vitorpamplona.quartz.buzz.presence.PresenceUpdateEvent
import com.vitorpamplona.quartz.buzz.presence.TypingIndicatorEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminAddMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminChangeRoleEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminRemoveMemberEvent
import com.vitorpamplona.quartz.buzz.relayAdmin.RelayAdminSetGrantEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendEvent
import com.vitorpamplona.quartz.buzz.slSendLater.ScheduledSendStatusEvent
import com.vitorpamplona.quartz.buzz.stream.CanvasEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageBookmarkedEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageDiffEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageEditEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessagePinnedEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageScheduledEvent
import com.vitorpamplona.quartz.buzz.stream.StreamMessageV2Event
import com.vitorpamplona.quartz.buzz.stream.StreamReminderEvent
import com.vitorpamplona.quartz.buzz.stream.SystemMessageEvent
import com.vitorpamplona.quartz.buzz.stream.sidecars.ChannelSummaryEvent
import com.vitorpamplona.quartz.buzz.stream.sidecars.PresenceSnapshotEvent
import com.vitorpamplona.quartz.buzz.teamCatalog.TeamCatalogEvent
import com.vitorpamplona.quartz.buzz.teams.TeamEvent
import com.vitorpamplona.quartz.buzz.workflow.ApprovalDenyEvent
import com.vitorpamplona.quartz.buzz.workflow.ApprovalGrantEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowApprovalDeniedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowApprovalGrantedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowApprovalRequestedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowCancelledEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowCompletedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowDefEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowFailedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowStepCompletedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowStepFailedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowStepStartedEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowTriggerEvent
import com.vitorpamplona.quartz.buzz.workflow.WorkflowTriggeredEvent
import com.vitorpamplona.quartz.buzz.wpWorkspaceProfile.SetWorkspaceProfileEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip29RelayGroups.metadata.GroupPinnedEvent
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The kinds of Buzz. Generated from `EventFactory`'s table when the kinds became a
 * registry; add a kind here, next to its peers, when you add its class.
 */
class BuzzKindModule : KindModule {
    override val kinds: IntArray =
        intArrayOf(
            AgentTurnMetricEvent.KIND,
            EngramEvent.KIND,
            AgentProfileEvent.KIND,
            ObserverFrameEvent.KIND,
            PersonaEvent.KIND,
            ArtifactEvent.KIND,
            ArtifactRemovalEvent.KIND,
            AuditEntryEvent.KIND,
            WindowBoundsEvent.KIND,
            ThreadWindowBoundsEvent.KIND,
            DmAddMemberEvent.KIND,
            DmCreatedEvent.KIND,
            DmHideEvent.KIND,
            DmOpenEvent.KIND,
            DmVisibilityEvent.KIND,
            ChannelPinsEvent.KIND,
            EventReminderEvent.KIND,
            ForumCommentEvent.KIND,
            ForumPostEvent.KIND,
            ForumVoteEvent.KIND,
            HuddleEndedEvent.KIND,
            HuddleGuidelinesEvent.KIND,
            HuddleLivenessEvent.KIND,
            HuddleParticipantJoinedEvent.KIND,
            HuddleParticipantLeftEvent.KIND,
            HuddleReactionEvent.KIND,
            HuddleStartedEvent.KIND,
            ArchiveRequestEvent.KIND,
            ArchivedIdentitiesListEvent.KIND,
            ArchivedIdentityEvent.KIND,
            UnarchiveRequestEvent.KIND,
            UnarchivedIdentityEvent.KIND,
            JobAcceptedEvent.KIND,
            JobCancelEvent.KIND,
            JobErrorEvent.KIND,
            JobProgressEvent.KIND,
            JobRequestEvent.KIND,
            JobResultEvent.KIND,
            ManagedAgentEvent.KIND,
            ModerationBanEvent.KIND,
            ModerationResolveReportEvent.KIND,
            ModerationTimeoutEvent.KIND,
            ModerationUntimeoutEvent.KIND,
            ProductFeedbackEvent.KIND,
            ProjectEvent.KIND,
            MemberAddedNotificationEvent.KIND,
            MemberRemovedNotificationEvent.KIND,
            PairingEvent.KIND,
            PushLeaseEvent.KIND,
            TypingIndicatorEvent.KIND,
            RelayAdminAddMemberEvent.KIND,
            RelayAdminChangeRoleEvent.KIND,
            RelayAdminRemoveMemberEvent.KIND,
            RelayAdminSetGrantEvent.KIND,
            ScheduledSendEvent.KIND,
            ScheduledSendStatusEvent.KIND,
            AgentRoleGrantEvent.KIND,
            CanvasEvent.KIND,
            StreamMessageBookmarkedEvent.KIND,
            StreamMessageDiffEvent.KIND,
            StreamMessageEditEvent.KIND,
            StreamMessagePinnedEvent.KIND,
            PinMessageEvent.KIND,
            UnpinMessageEvent.KIND,
            StreamMessageScheduledEvent.KIND,
            StreamMessageV2Event.KIND,
            StreamReminderEvent.KIND,
            SystemMessageEvent.KIND,
            ChannelSummaryEvent.KIND,
            PresenceSnapshotEvent.KIND,
            TeamEvent.KIND,
            TeamCatalogEvent.KIND,
            ApprovalDenyEvent.KIND,
            ApprovalGrantEvent.KIND,
            WorkflowApprovalDeniedEvent.KIND,
            WorkflowApprovalGrantedEvent.KIND,
            WorkflowApprovalRequestedEvent.KIND,
            WorkflowCancelledEvent.KIND,
            WorkflowCompletedEvent.KIND,
            WorkflowDefEvent.KIND,
            WorkflowFailedEvent.KIND,
            WorkflowStepCompletedEvent.KIND,
            WorkflowStepFailedEvent.KIND,
            WorkflowStepStartedEvent.KIND,
            WorkflowTriggerEvent.KIND,
            WorkflowTriggeredEvent.KIND,
            SetWorkspaceProfileEvent.KIND,
            PresenceUpdateEvent.KIND,
        )

    override val claims: IntArray =
        intArrayOf(
            GroupPinnedEvent.KIND,
        )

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
            AgentTurnMetricEvent.KIND -> {
                AgentTurnMetricEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EngramEvent.KIND -> {
                EngramEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AgentProfileEvent.KIND -> {
                AgentProfileEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ObserverFrameEvent.KIND -> {
                ObserverFrameEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PersonaEvent.KIND -> {
                PersonaEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArtifactEvent.KIND -> {
                ArtifactEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArtifactRemovalEvent.KIND -> {
                ArtifactRemovalEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AuditEntryEvent.KIND -> {
                AuditEntryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WindowBoundsEvent.KIND -> {
                WindowBoundsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ThreadWindowBoundsEvent.KIND -> {
                ThreadWindowBoundsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DmAddMemberEvent.KIND -> {
                DmAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DmCreatedEvent.KIND -> {
                DmCreatedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DmHideEvent.KIND -> {
                DmHideEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DmOpenEvent.KIND -> {
                DmOpenEvent(id, pubKey, createdAt, tags, content, sig)
            }

            DmVisibilityEvent.KIND -> {
                DmVisibilityEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelPinsEvent.KIND -> {
                ChannelPinsEvent(id, pubKey, createdAt, tags, content, sig)
            }

            EventReminderEvent.KIND -> {
                EventReminderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ForumCommentEvent.KIND -> {
                ForumCommentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ForumPostEvent.KIND -> {
                ForumPostEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ForumVoteEvent.KIND -> {
                ForumVoteEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleEndedEvent.KIND -> {
                HuddleEndedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleGuidelinesEvent.KIND -> {
                HuddleGuidelinesEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleLivenessEvent.KIND -> {
                HuddleLivenessEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleParticipantJoinedEvent.KIND -> {
                HuddleParticipantJoinedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleParticipantLeftEvent.KIND -> {
                HuddleParticipantLeftEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleReactionEvent.KIND -> {
                HuddleReactionEvent(id, pubKey, createdAt, tags, content, sig)
            }

            HuddleStartedEvent.KIND -> {
                HuddleStartedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArchiveRequestEvent.KIND -> {
                ArchiveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArchivedIdentitiesListEvent.KIND -> {
                ArchivedIdentitiesListEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ArchivedIdentityEvent.KIND -> {
                ArchivedIdentityEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UnarchiveRequestEvent.KIND -> {
                UnarchiveRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UnarchivedIdentityEvent.KIND -> {
                UnarchivedIdentityEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobAcceptedEvent.KIND -> {
                JobAcceptedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobCancelEvent.KIND -> {
                JobCancelEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobErrorEvent.KIND -> {
                JobErrorEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobProgressEvent.KIND -> {
                JobProgressEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobRequestEvent.KIND -> {
                JobRequestEvent(id, pubKey, createdAt, tags, content, sig)
            }

            JobResultEvent.KIND -> {
                JobResultEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ManagedAgentEvent.KIND -> {
                ManagedAgentEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationBanEvent.KIND -> {
                ModerationBanEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationResolveReportEvent.KIND -> {
                ModerationResolveReportEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationTimeoutEvent.KIND -> {
                ModerationTimeoutEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ModerationUntimeoutEvent.KIND -> {
                ModerationUntimeoutEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProductFeedbackEvent.KIND -> {
                ProductFeedbackEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ProjectEvent.KIND -> {
                ProjectEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MemberAddedNotificationEvent.KIND -> {
                MemberAddedNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            MemberRemovedNotificationEvent.KIND -> {
                MemberRemovedNotificationEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PairingEvent.KIND -> {
                PairingEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PushLeaseEvent.KIND -> {
                PushLeaseEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TypingIndicatorEvent.KIND -> {
                TypingIndicatorEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminAddMemberEvent.KIND -> {
                RelayAdminAddMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminChangeRoleEvent.KIND -> {
                RelayAdminChangeRoleEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminRemoveMemberEvent.KIND -> {
                RelayAdminRemoveMemberEvent(id, pubKey, createdAt, tags, content, sig)
            }

            RelayAdminSetGrantEvent.KIND -> {
                RelayAdminSetGrantEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ScheduledSendEvent.KIND -> {
                ScheduledSendEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ScheduledSendStatusEvent.KIND -> {
                ScheduledSendStatusEvent(id, pubKey, createdAt, tags, content, sig)
            }

            AgentRoleGrantEvent.KIND -> {
                AgentRoleGrantEvent(id, pubKey, createdAt, tags, content, sig)
            }

            CanvasEvent.KIND -> {
                CanvasEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageBookmarkedEvent.KIND -> {
                StreamMessageBookmarkedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageDiffEvent.KIND -> {
                StreamMessageDiffEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageEditEvent.KIND -> {
                StreamMessageEditEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessagePinnedEvent.KIND -> {
                StreamMessagePinnedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PinMessageEvent.KIND -> {
                PinMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            UnpinMessageEvent.KIND -> {
                UnpinMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageScheduledEvent.KIND -> {
                StreamMessageScheduledEvent(id, pubKey, createdAt, tags, content, sig)
            }

            StreamMessageV2Event.KIND -> {
                StreamMessageV2Event(id, pubKey, createdAt, tags, content, sig)
            }

            StreamReminderEvent.KIND -> {
                StreamReminderEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SystemMessageEvent.KIND -> {
                SystemMessageEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ChannelSummaryEvent.KIND -> {
                ChannelSummaryEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PresenceSnapshotEvent.KIND -> {
                PresenceSnapshotEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TeamEvent.KIND -> {
                TeamEvent(id, pubKey, createdAt, tags, content, sig)
            }

            TeamCatalogEvent.KIND -> {
                TeamCatalogEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ApprovalDenyEvent.KIND -> {
                ApprovalDenyEvent(id, pubKey, createdAt, tags, content, sig)
            }

            ApprovalGrantEvent.KIND -> {
                ApprovalGrantEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowApprovalDeniedEvent.KIND -> {
                WorkflowApprovalDeniedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowApprovalGrantedEvent.KIND -> {
                WorkflowApprovalGrantedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowApprovalRequestedEvent.KIND -> {
                WorkflowApprovalRequestedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowCancelledEvent.KIND -> {
                WorkflowCancelledEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowCompletedEvent.KIND -> {
                WorkflowCompletedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowDefEvent.KIND -> {
                WorkflowDefEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowFailedEvent.KIND -> {
                WorkflowFailedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowStepCompletedEvent.KIND -> {
                WorkflowStepCompletedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowStepFailedEvent.KIND -> {
                WorkflowStepFailedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowStepStartedEvent.KIND -> {
                WorkflowStepStartedEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowTriggerEvent.KIND -> {
                WorkflowTriggerEvent(id, pubKey, createdAt, tags, content, sig)
            }

            WorkflowTriggeredEvent.KIND -> {
                WorkflowTriggeredEvent(id, pubKey, createdAt, tags, content, sig)
            }

            SetWorkspaceProfileEvent.KIND -> {
                SetWorkspaceProfileEvent(id, pubKey, createdAt, tags, content, sig)
            }

            PresenceUpdateEvent.KIND -> {
                PresenceUpdateEvent(id, pubKey, createdAt, tags, content, sig)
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
            GroupPinnedEvent.KIND -> {
                when {
                    tags.any { it.size > 1 && it[0] == GroupIdTag.TAG_NAME } -> ThreadSummaryEvent(id, pubKey, createdAt, tags, content, sig)
                    else -> null
                }
            }

            else -> {
                null
            }
        }

    // The fields each searchable class splits into for NIP-50 search: what SearchFieldExtractor
    // used to hold for every kind. Keep a branch in step with its class's indexableContent().
    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                // Buzz agent/workspace kinds carry their metadata as JSON in `content`;
                // split each decoded object the way its indexableContent() concatenates it.
                is AgentProfileEvent -> {
                    event.profileOrNull()?.let { tiers(event, listOf(it.name, it.displayName), emptyList(), null) } ?: tiers(event, null, null, null)
                }

                is PersonaEvent -> {
                    event.personaOrNull()?.let { tiers(event, it.displayName, it.description, it.systemPrompt) } ?: tiers(event, null, null, null)
                }

                is ManagedAgentEvent -> {
                    event.agentOrNull()?.let { tiers(event, it.name, null, it.systemPrompt) } ?: tiers(event, null, null, null)
                }

                is TeamEvent -> {
                    event.teamOrNull()?.let { tiers(event, it.name, it.description, it.instructions) } ?: tiers(event, null, null, null)
                }

                is WorkflowDefEvent -> {
                    tiers(event, event.name(), null, event.content)
                }

                // kind 30178 -- the team and its members are what it is called; the
                // instructions and member prompts are the body indexableContent() joins.
                is TeamCatalogEvent -> {
                    event.catalogOrNull()?.let { catalog ->
                        tiers(
                            event,
                            listOf(catalog.name) + catalog.members.map { it.displayName },
                            listOf(catalog.description),
                            (listOf(catalog.instructions) + catalog.members.map { it.systemPrompt }).filterNotNull().joinToString("\n"),
                        )
                    } ?: tiers(event, null, null, null)
                }

                // kind 45010 -- textBody() already drops a JSON (non-prose) payload.
                is ArtifactEvent -> {
                    tiers(event, event.title(), null, event.textBody())
                }

                // kind 30621 -- the name (or slug) titles the project; its description is secondary.
                is ProjectEvent -> {
                    tiers(event, event.displayName(), event.description(), null)
                }

                is ChannelSummaryEvent -> {
                    event.summary()?.let { tiers(event, listOf(it.name), listOf(it.about, it.topic, it.purpose), null) } ?: tiers(event, null, null, null)
                }

                // kind 40008 -- the body is a unified diff; only the summary is indexed.
                is StreamMessageDiffEvent -> {
                    tiers(event, null, event.description(), null)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName> get() = Names.MAP

    companion object {
        private object Names {
            val MAP: Map<Int, KindName> =
                mapOf(
                    AgentTurnMetricEvent.KIND to KindName("Agent Turn Metric", null),
                    EngramEvent.KIND to KindName("Agent Engram", null),
                    ObserverFrameEvent.KIND to KindName("Agent Observer Frame", null),
                    PairingEvent.KIND to KindName("Device Pairing", null),
                    PushLeaseEvent.KIND to KindName("Push Lease", null),
                    EventReminderEvent.KIND to KindName("Event Reminder", null),
                    ManagedAgentEvent.KIND to KindName("Managed Agent", null),
                    ThreadWindowBoundsEvent.KIND to KindName("Thread Window Bounds", null),
                    WindowBoundsEvent.KIND to KindName("Channel Window Bounds", null),
                    ArtifactEvent.KIND to KindName("Agent Artifact", null),
                    AuditEntryEvent.KIND to KindName("Audit Entry", null),
                    ChannelSummaryEvent.KIND to KindName("Channel Summary", null),
                    PresenceSnapshotEvent.KIND to KindName("Presence Snapshot", null),
                    ArchivedIdentityEvent.KIND to KindName("Archived Identity", null),
                    UnarchivedIdentityEvent.KIND to KindName("Unarchived Identity", null),
                    RelayAdminAddMemberEvent.KIND to KindName("Relay Admin Add Member", null),
                    RelayAdminRemoveMemberEvent.KIND to KindName("Relay Admin Remove Member", null),
                    RelayAdminSetGrantEvent.KIND to KindName("Relay Admin Set Grant", null),
                    ScheduledSendEvent.KIND to KindName("Scheduled Send", null),
                    ScheduledSendStatusEvent.KIND to KindName("Scheduled Send Status", null),
                    AgentRoleGrantEvent.KIND to KindName("Agent Role Grant", null),
                    RelayAdminChangeRoleEvent.KIND to KindName("Relay Admin Change Role", null),
                    SetWorkspaceProfileEvent.KIND to KindName("Set Workspace Profile", null),
                    ArchiveRequestEvent.KIND to KindName("Archive Request", null),
                    UnarchiveRequestEvent.KIND to KindName("Unarchive Request", null),
                    ModerationBanEvent.KIND to KindName("Moderation Ban", null),
                    ModerationTimeoutEvent.KIND to KindName("Moderation Timeout", null),
                    ModerationUntimeoutEvent.KIND to KindName("Moderation Untimeout", null),
                    ModerationResolveReportEvent.KIND to KindName("Moderation Resolve Report", null),
                    AgentProfileEvent.KIND to KindName("Agent Profile", null),
                    ArchivedIdentitiesListEvent.KIND to KindName("Archived Identities List", null),
                    PresenceUpdateEvent.KIND to KindName("Presence Update", null),
                    TypingIndicatorEvent.KIND to KindName("Typing Indicator", null),
                    HuddleReactionEvent.KIND to KindName("Huddle Reaction", null),
                    PersonaEvent.KIND to KindName("Persona", null),
                    TeamEvent.KIND to KindName("Team", null),
                    TeamCatalogEvent.KIND to KindName("Team Catalog", null),
                    WorkflowDefEvent.KIND to KindName("Workflow Definition", null),
                    ProjectEvent.KIND to KindName("Project", null),
                    DmVisibilityEvent.KIND to KindName("DM Visibility", null),
                    ChannelPinsEvent.KIND to KindName("Channel Pins", null),
                    StreamMessageV2Event.KIND to KindName("Stream Message v2", null),
                    StreamMessageEditEvent.KIND to KindName("Stream Message Edit", null),
                    StreamMessagePinnedEvent.KIND to KindName("Stream Message Pinned", null),
                    PinMessageEvent.KIND to KindName("Pin Message", null),
                    UnpinMessageEvent.KIND to KindName("Unpin Message", null),
                    StreamMessageBookmarkedEvent.KIND to KindName("Stream Message Bookmarked", null),
                    StreamMessageScheduledEvent.KIND to KindName("Stream Message Scheduled", null),
                    StreamReminderEvent.KIND to KindName("Stream Reminder", null),
                    StreamMessageDiffEvent.KIND to KindName("Stream Message Diff", null),
                    SystemMessageEvent.KIND to KindName("System Message", null),
                    CanvasEvent.KIND to KindName("Canvas", null),
                    DmCreatedEvent.KIND to KindName("DM Created", null),
                    DmOpenEvent.KIND to KindName("DM Open", null),
                    DmAddMemberEvent.KIND to KindName("DM Add Member", null),
                    DmHideEvent.KIND to KindName("DM Hide", null),
                    ProductFeedbackEvent.KIND to KindName("Product Feedback", null),
                    JobRequestEvent.KIND to KindName("Job Request", null),
                    JobAcceptedEvent.KIND to KindName("Job Accepted", null),
                    JobProgressEvent.KIND to KindName("Job Progress", null),
                    JobResultEvent.KIND to KindName("Job Result", null),
                    JobCancelEvent.KIND to KindName("Job Cancel", null),
                    JobErrorEvent.KIND to KindName("Job Error", null),
                    MemberAddedNotificationEvent.KIND to KindName("Member Added Notification", null),
                    MemberRemovedNotificationEvent.KIND to KindName("Member Removed Notification", null),
                    ForumPostEvent.KIND to KindName("Forum Post", null),
                    ForumVoteEvent.KIND to KindName("Forum Vote", null),
                    ForumCommentEvent.KIND to KindName("Forum Comment", null),
                    ArtifactRemovalEvent.KIND to KindName("Artifact Removal", null),
                    WorkflowTriggeredEvent.KIND to KindName("Workflow Triggered", null),
                    WorkflowStepStartedEvent.KIND to KindName("Workflow Step Started", null),
                    WorkflowStepCompletedEvent.KIND to KindName("Workflow Step Completed", null),
                    WorkflowStepFailedEvent.KIND to KindName("Workflow Step Failed", null),
                    WorkflowCompletedEvent.KIND to KindName("Workflow Completed", null),
                    WorkflowFailedEvent.KIND to KindName("Workflow Failed", null),
                    WorkflowCancelledEvent.KIND to KindName("Workflow Cancelled", null),
                    WorkflowApprovalRequestedEvent.KIND to KindName("Workflow Approval Requested", null),
                    WorkflowApprovalGrantedEvent.KIND to KindName("Workflow Approval Granted", null),
                    WorkflowApprovalDeniedEvent.KIND to KindName("Workflow Approval Denied", null),
                    WorkflowTriggerEvent.KIND to KindName("Workflow Trigger", null),
                    ApprovalGrantEvent.KIND to KindName("Approval Grant", null),
                    ApprovalDenyEvent.KIND to KindName("Approval Deny", null),
                    HuddleStartedEvent.KIND to KindName("Huddle Started", null),
                    HuddleParticipantJoinedEvent.KIND to KindName("Huddle Participant Joined", null),
                    HuddleParticipantLeftEvent.KIND to KindName("Huddle Participant Left", null),
                    HuddleEndedEvent.KIND to KindName("Huddle Ended", null),
                    HuddleLivenessEvent.KIND to KindName("Huddle Liveness", null),
                    HuddleGuidelinesEvent.KIND to KindName("Huddle Guidelines", null),
                )
        }
    }
}
