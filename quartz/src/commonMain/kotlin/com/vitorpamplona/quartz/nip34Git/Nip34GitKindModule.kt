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
@file:Suppress("DEPRECATION")

package com.vitorpamplona.quartz.nip34Git

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip14Subject.subject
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
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.nip34Git` for `KindRegistry`: `GitIssueEvent`
 * (1621), `GitReplyEvent` (1622), `GitPatchEvent` (1617), `GitPullRequestEvent` (1618),
 * `GitPullRequestUpdateEvent` (1619), `GitRepositoryEvent` (30617), `GitRepositoryStateEvent`
 * (30618), `GitStatusOpenEvent` (1630), `GitStatusAppliedEvent` (1631), `GitStatusClosedEvent`
 * (1632), `GitStatusDraftEvent` (1633), `GitCoverNoteEvent` (1624), `GitReviewEvent` (7321),
 * `CiManualTriggerEvent` (9840), `CiJobResultEvent` (9841), `CiWorkflowResultEvent` (9842),
 * `CiServiceRequestEvent` (9843), `CiServiceStopEvent` (9844), `CiWorkflowProgressEvent` (39842),
 * `CiCoordinatorAdvertisementEvent` (19843), `CiRequestReadinessListEvent` (19844),
 * `CiRepositoryStatusEvent` (39844), `CiSecretUpdateEvent` (29846), `UserGraspListEvent` (10317).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object Nip34GitKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(GitIssueEvent.KIND, GitReplyEvent.KIND, GitPatchEvent.KIND, GitPullRequestEvent.KIND, GitPullRequestUpdateEvent.KIND, GitRepositoryEvent.KIND, GitRepositoryStateEvent.KIND, GitStatusOpenEvent.KIND, GitStatusAppliedEvent.KIND, GitStatusClosedEvent.KIND, GitStatusDraftEvent.KIND, GitCoverNoteEvent.KIND, GitReviewEvent.KIND, CiManualTriggerEvent.KIND, CiJobResultEvent.KIND, CiWorkflowResultEvent.KIND, CiServiceRequestEvent.KIND, CiServiceStopEvent.KIND, CiWorkflowProgressEvent.KIND, CiCoordinatorAdvertisementEvent.KIND, CiRequestReadinessListEvent.KIND, CiRepositoryStatusEvent.KIND, CiSecretUpdateEvent.KIND, UserGraspListEvent.KIND)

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

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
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

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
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
                GitPullRequestEvent.KIND to KindName("Git Pull Request", "34"),
                GitPullRequestUpdateEvent.KIND to KindName("Git PR Update", "34"),
                GitReviewEvent.KIND to KindName("Git Review", "34"),
                UserGraspListEvent.KIND to KindName("GRASP Servers", "34"),
                GitRepositoryStateEvent.KIND to KindName("Git Repo State", "34"),
                GitStatusOpenEvent.KIND to KindName("Git Status Open", "34"),
                GitStatusAppliedEvent.KIND to KindName("Git Status Applied", "34"),
                GitStatusClosedEvent.KIND to KindName("Git Status Closed", "34"),
                GitStatusDraftEvent.KIND to KindName("Git Status Draft", "34"),
            )
}
