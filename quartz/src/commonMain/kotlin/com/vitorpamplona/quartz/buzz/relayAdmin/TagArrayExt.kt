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
package com.vitorpamplona.quartz.buzz.relayAdmin

import com.vitorpamplona.quartz.buzz.relayAdmin.tags.RoleTag
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.RosterGrant
import com.vitorpamplona.quartz.buzz.relayAdmin.tags.SetGrantTag
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArray
import com.vitorpamplona.quartz.nip01Core.tags.people.PTag

/** The command target — the single `p` tag pubkey. */
fun TagArray.relayAdminTarget(): HexKey? = firstNotNullOfOrNull(PTag::parseKey)

/** The `role` tag value, if present. */
fun TagArray.relayAdminRole(): String? = firstNotNullOfOrNull(RoleTag::parse)

/** The single well-formed kind:9034 `grant` tag, or null when there is none or more than one. */
fun TagArray.relayAdminGrantChange(): SetGrantTag? {
    var found: SetGrantTag? = null
    var count = 0
    forEach { tag ->
        if (tag.isNotEmpty() && tag[0] == SetGrantTag.TAG_NAME) {
            count++
            found = SetGrantTag.parse(tag)
        }
    }
    return if (count == 1) found else null
}

/**
 * The community grants a Buzz kind:13534 roster lists, per member: `["grant", <pubkey>, <grant>]`
 * tags folded into pubkey → grants (tag order, no repeats). A roster from a relay without grants,
 * or a plain NIP-43 list, gives an empty map.
 */
fun TagArray.buzzRosterGrants(): Map<HexKey, List<String>> {
    val out = LinkedHashMap<HexKey, MutableList<String>>()
    forEach { tag ->
        val grant = RosterGrant.parse(tag) ?: return@forEach
        val list = out.getOrPut(grant.pubKey) { ArrayList(1) }
        if (grant.grant !in list) list.add(grant.grant)
    }
    return out
}
