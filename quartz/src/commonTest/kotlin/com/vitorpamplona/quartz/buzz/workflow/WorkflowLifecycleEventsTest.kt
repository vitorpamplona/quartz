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

import kotlin.test.Test
import kotlin.test.assertEquals

/** The relay-emitted workflow lifecycle kinds (46001-46007, 46011, 46012) are each scoped to the workflow's channel. */
class WorkflowLifecycleEventsTest {
    private val channel = "3f2504e0-4f89-41d3-9a0c-0305e82c3301"
    private val content = """{"run_id":"r1"}"""
    private val pubKey = "f".repeat(64)

    @Test
    fun buildScopesEveryLifecycleEventToItsChannel() {
        // kind to (kind read back, channel read back, content read back)
        val cases =
            listOf(
                46001 to WorkflowTriggeredEvent.build(channel, content).let { WorkflowTriggeredEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46002 to WorkflowStepStartedEvent.build(channel, content).let { WorkflowStepStartedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46003 to WorkflowStepCompletedEvent.build(channel, content).let { WorkflowStepCompletedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46004 to WorkflowStepFailedEvent.build(channel, content).let { WorkflowStepFailedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46005 to WorkflowCompletedEvent.build(channel, content).let { WorkflowCompletedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46006 to WorkflowFailedEvent.build(channel, content).let { WorkflowFailedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46007 to WorkflowCancelledEvent.build(channel, content).let { WorkflowCancelledEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46011 to WorkflowApprovalGrantedEvent.build(channel, content).let { WorkflowApprovalGrantedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
                46012 to WorkflowApprovalDeniedEvent.build(channel, content).let { WorkflowApprovalDeniedEvent("00", pubKey, it.createdAt, it.tags, it.content, "sig") }.let { Triple(it.kind, it.channel(), it.content) },
            )
        for ((kind, read) in cases) {
            assertEquals(Triple(kind, channel, content), read, "kind $kind")
        }
    }
}
