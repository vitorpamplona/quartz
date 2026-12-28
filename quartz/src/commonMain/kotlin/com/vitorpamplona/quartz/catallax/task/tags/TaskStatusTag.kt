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
package com.vitorpamplona.quartz.catallax.task.tags

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** Where a Catallax task is in its life, from the draft NIP's `status` values. */
enum class CatallaxTaskStatus(
    val code: String,
) {
    PROPOSED("proposed"),
    FUNDED("funded"),
    IN_PROGRESS("in_progress"),
    SUBMITTED("submitted"),
    CONCLUDED("concluded"),

    /**
     * Not in the draft NIP: Gleaner and grantless.org publish it for a task that takes workers.
     * Seen on relay.grantless.org, 2026-12-28.
     */
    OPEN("open"),
    ;

    companion object {
        fun fromCode(code: String): CatallaxTaskStatus? = entries.firstOrNull { it.code == code }
    }
}

/** `["status", "<proposed|funded|in_progress|submitted|concluded>"]` */
class TaskStatusTag {
    companion object {
        const val TAG_NAME = "status"

        fun parse(tag: Array<String>): CatallaxTaskStatus? {
            ensure(tag.has(1)) { return null }
            ensure(tag[0] == TAG_NAME) { return null }
            return CatallaxTaskStatus.fromCode(tag[1])
        }

        fun assemble(status: CatallaxTaskStatus) = arrayOf(TAG_NAME, status.code)
    }
}
