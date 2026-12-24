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
package com.vitorpamplona.quartz.buzz.workflow

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip50Search.IndexableFields
import com.vitorpamplona.quartz.nip50Search.SearchFieldExtractor

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.workflow` for `KindRegistry`:
 * `ApprovalDenyEvent` (46031), `ApprovalGrantEvent` (46030), `WorkflowApprovalDeniedEvent`
 * (46012), `WorkflowApprovalGrantedEvent` (46011), `WorkflowApprovalRequestedEvent` (46010),
 * `WorkflowCancelledEvent` (46007), `WorkflowCompletedEvent` (46005), `WorkflowDefEvent` (30620),
 * `WorkflowFailedEvent` (46006), `WorkflowStepCompletedEvent` (46003), `WorkflowStepFailedEvent`
 * (46004), `WorkflowStepStartedEvent` (46002), `WorkflowTriggerEvent` (46020),
 * `WorkflowTriggeredEvent` (46001).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzWorkflowKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(ApprovalDenyEvent.KIND, ApprovalGrantEvent.KIND, WorkflowApprovalDeniedEvent.KIND, WorkflowApprovalGrantedEvent.KIND, WorkflowApprovalRequestedEvent.KIND, WorkflowCancelledEvent.KIND, WorkflowCompletedEvent.KIND, WorkflowDefEvent.KIND, WorkflowFailedEvent.KIND, WorkflowStepCompletedEvent.KIND, WorkflowStepFailedEvent.KIND, WorkflowStepStartedEvent.KIND, WorkflowTriggerEvent.KIND, WorkflowTriggeredEvent.KIND)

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

            else -> {
                null
            }
        }

    override fun indexableFields(event: Event): IndexableFields? =
        with(SearchFieldExtractor) {
            when (event) {
                is WorkflowDefEvent -> {
                    tiers(event, event.name(), null, event.content)
                }

                else -> {
                    null
                }
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                WorkflowDefEvent.KIND to KindName("Workflow Definition", null),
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
            )
}
