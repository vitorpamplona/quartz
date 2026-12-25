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
package com.vitorpamplona.quartz.concord.cord04Roles.timeouts

import com.vitorpamplona.quartz.concord.cord04Roles.AuthorityCitation
import com.vitorpamplona.quartz.concord.cord04Roles.control.tags.VacTag
import com.vitorpamplona.quartz.concord.cord04Roles.soleConcordTarget
import com.vitorpamplona.quartz.concord.cord04Roles.timeouts.tags.UntilTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray

/** The member a Timeout silences: its one `p`, or null when it has none, several or a malformed one (CORD-04 §8). */
fun TagArray.timeoutTarget(): HexKey? = soleConcordTarget()

/** The Timeout's `until` in unix seconds, or null when it is missing, repeated or malformed (CORD-04 §8). */
fun TagArray.timeoutUntil(): Long? {
    var found: Long? = null
    var count = 0
    for (tag in this) {
        if (tag.isEmpty() || tag[0] != UntilTag.TAG_NAME) continue
        count++
        found = UntilTag.parse(tag) ?: return null
    }
    return if (count == 1) found else null
}

/** The Grant a moderator's Timeout cites (`vac`, CORD-04 §5), or null when it cites none. */
fun TagArray.timeoutCitation(): AuthorityCitation? = firstOrNull { VacTag.isTag(it) }?.let { VacTag.parse(it) }
