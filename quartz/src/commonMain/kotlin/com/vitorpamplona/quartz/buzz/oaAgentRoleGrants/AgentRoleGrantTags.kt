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
package com.vitorpamplona.quartz.buzz.oaAgentRoleGrants

import com.vitorpamplona.quartz.nip01Core.core.has
import com.vitorpamplona.quartz.utils.ensure

/** The role a kind:30181 grant delegates. [ADMIN] covers [USE]. */
enum class AgentRole(
    val code: String,
) {
    /** Placement: the group's owners, admins and members may add an `owner_only` agent to channels. */
    ADMIN("admin"),

    /** Use of the agent, which its host enforces; no placement. */
    USE("use"),
    ;

    companion object {
        fun parse(code: String?): AgentRole? = entries.firstOrNull { it.code == code }
    }
}

/** The `state` of a kind:30181 grant. */
enum class AgentGrantState(
    val code: String,
) {
    ACTIVE("active"),
    RETIRED("retired"),
    ;

    companion object {
        fun parse(code: String?): AgentGrantState? = entries.firstOrNull { it.code == code }
    }
}

/** `["role", "admin"|"use"]` on a kind:30181 grant. */
object AgentRoleTag {
    const val TAG_NAME = "role"

    fun parse(tag: Array<String>): String? {
        ensure(tag.has(1)) { return null }
        ensure(tag[0] == TAG_NAME) { return null }
        return tag[1]
    }

    fun assemble(role: String) = arrayOf(TAG_NAME, role)
}

/** `["state", "active"|"retired"]` on a kind:30181 grant. */
object AgentGrantStateTag {
    const val TAG_NAME = "state"

    fun parse(tag: Array<String>): String? {
        ensure(tag.has(1)) { return null }
        ensure(tag[0] == TAG_NAME) { return null }
        return tag[1]
    }

    fun assemble(state: String) = arrayOf(TAG_NAME, state)
}

/** Splits a grant's `39000:<relay pubkey>:<group id>` group address. */
object AgentRoleGrantAddress {
    private const val PREFIX = "39000:"

    fun relayOf(address: String): String? {
        if (!address.startsWith(PREFIX)) return null
        val end = address.indexOf(':', PREFIX.length)
        if (end < 0) return null
        return address.substring(PREFIX.length, end)
    }

    fun groupOf(address: String): String? {
        if (!address.startsWith(PREFIX)) return null
        val end = address.indexOf(':', PREFIX.length)
        if (end < 0 || end == address.length - 1) return null
        return address.substring(end + 1)
    }
}
