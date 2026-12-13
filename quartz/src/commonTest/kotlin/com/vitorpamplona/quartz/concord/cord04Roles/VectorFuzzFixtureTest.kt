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
package com.vitorpamplona.quartz.concord.cord04Roles

import com.vitorpamplona.quartz.TestResourceLoader
import com.vitorpamplona.quartz.concord.cord02Community.ConcordCommunityState
import com.vitorpamplona.quartz.concord.crypto.ConcordKeyDerivation
import com.vitorpamplona.quartz.concord.envelope.ConcordStreamEnvelope
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Differential conformance against Vector's fuzzers, through the fixtures Armada ships
 * (`src/concord/lib/fixtures/cord25/{roster,channel}_fuzz.json`): random Control Planes Vector
 * built and folded (Roles, Grants, `@everyone`, Tenures, deletions, forks, Banlists; Channels),
 * each served whole and in withheld slices. Quartz must fold every slice served without floors to
 * the same Roster, Banlist and Channels. The floored slices (a withheld slice over a stored head)
 * exercise a store Quartz keeps differently and are not compared here.
 */
class VectorFuzzFixtureTest {
    private class Case(
        json: JsonObject,
    ) {
        val seed = json["seed"]!!.jsonPrimitive.long
        private val community = json["community"]!!.jsonObject
        val id = community["id"]!!.jsonPrimitive.content
        val owner = community["owner"]!!.jsonPrimitive.content
        private val root = community["root"]!!.jsonPrimitive.content
        private val rootEpoch = community["root_epoch"]!!.jsonPrimitive.long
        private val controlPk = (community["control_pk"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        val slices = json["slices"]!!.jsonArray.map { it.jsonObject }

        val editions: Map<String, ControlEdition> by lazy {
            val read = ConcordKeyDerivation.controlPlaneKey(root.hexToByteArray(), id.hexToByteArray(), rootEpoch)
            val address = controlPk ?: read.publicKeyHex
            json["events"]!!
                .jsonArray
                .map { Event.fromJson(it.toString()) }
                .filter { it.kind == 1059 && it.pubKey == address }
                .mapNotNull { ConcordStreamEnvelope.openOrNull(it, address, read.conversationKey) }
                .mapNotNull { ControlEdition.fromOpened(it) }
                .associateBy { it.rumorId }
        }

        fun unflooredSlices() = slices.filter { it["floors"]!!.jsonPrimitive.content == "false" }

        fun served(slice: JsonObject): List<ControlEdition> {
            val ids = slice["served"]!!.jsonArray.map { it.jsonPrimitive.content }
            val out = ids.mapNotNull { editions[it] }
            assertEquals(ids.size, out.size, "seed $seed: every served edition opens")
            return out
        }

        fun fold(slice: JsonObject) = ConcordCommunityState.fold(served(slice), id.hexToByteArray(), owner, emptyMap())
    }

    private fun load(name: String) =
        Json
            .parseToJsonElement(TestResourceLoader().loadString("concord/cord25/$name.json"))
            .jsonArray
            .map { Case(it.jsonObject) }

    private fun strings(e: Any?) = (e as JsonArray).map { it.jsonPrimitive.content }

    @Test
    fun rosterFuzzSlicesFoldAsVectorDoes() {
        var compared = 0
        for (c in load("roster_fuzz")) {
            for ((i, slice) in c.unflooredSlices().withIndex()) {
                val label = "seed ${c.seed} slice $i"
                val vector = slice["vector"]!!.jsonObject
                val state = c.fold(slice)
                val roster = state.authority.rankedRoster()
                assertEquals((vector["everyone"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content, roster?.everyone?.toWire(), "$label @everyone")
                val theirRoles =
                    vector["roles"]!!
                        .jsonArray
                        .map { it.jsonObject }
                        .map { listOf(it["id"]!!.jsonPrimitive.content, (it["rank"] as? JsonPrimitive)?.takeIf { r -> r !is JsonNull }?.content, it["permissions"]!!.jsonPrimitive.content, it["name"]!!.jsonPrimitive.content) }
                        .sortedBy { it[0] }
                val myRoles =
                    roster
                        ?.roles
                        .orEmpty()
                        .map { listOf(it.roleId, it.rank, it.permissions.toWire(), it.name) }
                        .sortedBy { it[0] }
                if (roster != null) assertEquals(theirRoles, myRoles, "$label roles")
                val myGrants =
                    roster
                        ?.grants
                        .orEmpty()
                        .map { it.member + ":" + it.roleIds.sorted().joinToString(",") }
                        .sorted()
                if (roster != null) assertEquals(strings(vector["grants"]).sorted(), myGrants, "$label grants")
                assertEquals(strings(vector["banned"]).sorted(), state.authority.bannedMembers().sorted(), "$label banned")
                compared++
            }
        }
        assertTrue(compared >= 50, "compared $compared slices")
    }

    @Test
    fun channelFuzzSlicesFoldAsVectorDoes() {
        var compared = 0
        for (c in load("channel_fuzz")) {
            for ((i, slice) in c.unflooredSlices().withIndex()) {
                val label = "seed ${c.seed} slice $i"
                val theirs =
                    slice["vector"]!!
                        .jsonObject["channels"]!!
                        .jsonArray
                        .map { it.jsonObject }
                        .map { listOf(it["id"]!!.jsonPrimitive.content, it["name"]!!.jsonPrimitive.content, it["private"]!!.jsonPrimitive.content) }
                        .sortedBy { it[0] }
                val mine =
                    c
                        .fold(slice)
                        .channels.values
                        .map { listOf(it.channelIdHex, it.definition.name, it.definition.private.toString()) }
                        .sortedBy { it[0] }
                assertEquals(theirs, mine, "$label channels")
                compared++
            }
        }
        assertTrue(compared >= 50, "compared $compared slices")
    }
}
