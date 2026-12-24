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
package com.vitorpamplona.quartz.buzz.jobs

import com.vitorpamplona.quartz.kinds.KindModule
import com.vitorpamplona.quartz.kinds.KindName
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/**
 * The event kinds of `com.vitorpamplona.quartz.buzz.jobs` for `KindRegistry`: `JobAcceptedEvent`
 * (43002), `JobCancelEvent` (43005), `JobErrorEvent` (43006), `JobProgressEvent` (43003),
 * `JobRequestEvent` (43001), `JobResultEvent` (43004).
 *
 * `AllKinds` lists it, and the registry installs it unless the app opts out (`KindAutoInstall`);
 * an app that does installs it with `KindRegistry.install`.
 */
object BuzzJobsKindModule : KindModule() {
    override val kinds: IntArray get() = intArrayOf(JobAcceptedEvent.KIND, JobCancelEvent.KIND, JobErrorEvent.KIND, JobProgressEvent.KIND, JobRequestEvent.KIND, JobResultEvent.KIND)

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

            else -> {
                null
            }
        }

    override val names: Map<Int, KindName>
        get() =
            mapOf(
                JobRequestEvent.KIND to KindName("Job Request", null),
                JobAcceptedEvent.KIND to KindName("Job Accepted", null),
                JobProgressEvent.KIND to KindName("Job Progress", null),
                JobResultEvent.KIND to KindName("Job Result", null),
                JobCancelEvent.KIND to KindName("Job Cancel", null),
                JobErrorEvent.KIND to KindName("Job Error", null),
            )
}
