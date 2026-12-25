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
package com.vitorpamplona.quartz.nip29RelayGroups.moderation

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.HexKey
import com.vitorpamplona.quartz.nip01Core.core.TagArrayBuilder
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzAdminAddsTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzGroupHandleTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzMentionableTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzTopicTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.BuzzUnlistedTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.ChildTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.CodeTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupIdTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.GroupPin
import com.vitorpamplona.quartz.nip29RelayGroups.tags.ParentTag
import com.vitorpamplona.quartz.nip29RelayGroups.tags.PreviousTag

fun <T : Event> TagArrayBuilder<T>.groupId(groupId: String) = addUnique(GroupIdTag.assemble(groupId))

/**
 * Adds the NIP-29 timeline references as ONE `previous` tag holding every prefix
 * (`["previous", "eb96c864", "2db75638", …]`). Nothing is added for an empty list.
 */
fun <T : Event> TagArrayBuilder<T>.previous(eventIdPrefixes: List<String>): TagArrayBuilder<T> {
    PreviousTag.assemble(eventIdPrefixes)?.let { addUnique(it) }
    return this
}

/** Appends the ordered pin list (`e` and `a` references) of a kind-9010 / kind-39005 event. */
fun <T : Event> TagArrayBuilder<T>.groupPins(pins: List<GroupPin>): TagArrayBuilder<T> {
    pins.forEach { add(it.toTagArray()) }
    return this
}

/** Sets the subgroup `parent` tag (the parent group's id). At most one per event. */
fun <T : Event> TagArrayBuilder<T>.parentGroup(parentGroupId: String) = addUnique(ParentTag.assemble(parentGroupId))

/** Appends the ordered `child` subgroup tags. */
fun <T : Event> TagArrayBuilder<T>.childGroups(childGroupIds: List<String>) = addAll(ChildTag.assemble(childGroupIds))

fun <T : Event> TagArrayBuilder<T>.userPubKey(pubKey: HexKey) = add(arrayOf("p", pubKey))

fun <T : Event> TagArrayBuilder<T>.userPubKeyWithRoles(
    pubKey: HexKey,
    roles: List<String>,
) = add(arrayOf("p", pubKey, *roles.toTypedArray()))

fun <T : Event> TagArrayBuilder<T>.inviteCode(code: String) = addUnique(CodeTag.assemble(code))

/**
 * Buzz only: sets **admin-only adds** on a create (9007) or edit (9002), `["admin_adds", "true"|"false"]`
 * ([BuzzAdminAddsTag]). Owners and admins only; check the relay's NIP-11 for
 * [BuzzAdminAddsTag.NIP11_EXTENSION] first, since an older relay ignores it.
 */
fun <T : Event> TagArrayBuilder<T>.buzzAdminAdds(on: Boolean) = addUnique(BuzzAdminAddsTag.assemble(on))

/**
 * Buzz only: makes a channel **unlisted** (or listed again) on a create (9007) or edit (9002),
 * `["unlisted", "true"|"false"]` ([BuzzUnlistedTag]). Owners and admins only; check the relay's NIP-11
 * for [BuzzUnlistedTag.NIP11_EXTENSION] first, since an older relay ignores it and lists the channel.
 */
fun <T : Event> TagArrayBuilder<T>.buzzUnlisted(on: Boolean) = addUnique(BuzzUnlistedTag.assemble(on))

/**
 * Buzz only: sets a channel's **topic** on an edit (9002), `["topic", <topic>]` ([BuzzTopicTag]); `""`
 * clears it. Any member who may post may change it.
 */
fun <T : Event> TagArrayBuilder<T>.buzzTopic(topic: String) = addUnique(BuzzTopicTag.assemble(topic))

/**
 * Buzz only: sets a group's **handle** on a create (9007) or edit (9002), `["handle", <handle>]`
 * ([BuzzGroupHandleTag]). Owners and admins only, groups only.
 */
fun <T : Event> TagArrayBuilder<T>.buzzGroupHandle(handle: String) = addUnique(BuzzGroupHandleTag.assemble(handle))

/**
 * Buzz only: turns a group's **mentionable** setting on or off on a create (9007) or edit (9002),
 * `["mentionable", "true"|"false"]` ([BuzzMentionableTag]). Owners and admins only, groups only.
 */
fun <T : Event> TagArrayBuilder<T>.buzzMentionable(on: Boolean) = addUnique(BuzzMentionableTag.assemble(on))
