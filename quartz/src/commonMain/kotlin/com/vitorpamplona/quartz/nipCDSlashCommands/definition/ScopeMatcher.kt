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
package com.vitorpamplona.quartz.nipCDSlashCommands.definition

import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import com.vitorpamplona.quartz.nipCDSlashCommands.definition.tags.ScopeTag

/**
 * Whether an event is in these scopes. They combine like a filter: those of one type (one tag name,
 * for `tag` scopes) are alternatives, types must all match, and an absent type is unrestricted.
 *
 * [relays] are the ones the event is, or will be, on; null when that isn't known, which leaves the
 * relay scopes out. The event itself is not required, so a composer can ask before it exists.
 */
fun List<ScopeTag>.inScope(
    kind: Int,
    author: HexKey,
    tags: TagArray,
    relays: Set<NormalizedRelayUrl>?,
): Boolean {
    if (isEmpty()) return true
    if (any { it is ScopeTag.Unknown }) return false

    val kinds = filterIsInstance<ScopeTag.OfKind>()
    if (kinds.isNotEmpty() && kinds.none { it.kind == kind }) return false

    val authors = filterIsInstance<ScopeTag.ByAuthor>()
    if (authors.isNotEmpty() && authors.none { it.pubKey == author }) return false

    val onRelays = filterIsInstance<ScopeTag.OnRelay>()
    if (relays != null && onRelays.isNotEmpty() && onRelays.none { it.relay in relays }) return false

    return filterIsInstance<ScopeTag.WithTag>().groupBy { it.name }.all { (name, alternatives) ->
        tags.any { tag -> tag.size > 1 && tag[0] == name && tag[1].isNotEmpty() && alternatives.any { it.value == null || it.value == tag[1] } }
    }
}
