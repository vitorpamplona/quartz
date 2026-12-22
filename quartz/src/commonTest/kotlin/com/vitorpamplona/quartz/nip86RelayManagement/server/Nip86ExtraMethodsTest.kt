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
package com.vitorpamplona.quartz.nip86RelayManagement.server

import com.vitorpamplona.quartz.nip11RelayInfo.Nip11RelayInformation
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Method
import com.vitorpamplona.quartz.nip86RelayManagement.rpc.Nip86Request
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A relay's own read-only NIP-86 methods: offered, answered, admin-only, and never a spec name. */
class Nip86ExtraMethodsTest {
    private val admin = "aa".padEnd(64, '0')
    private val stranger = "bb".padEnd(64, '0')

    private val info =
        object : Nip86Server.InfoHolder {
            var doc = Nip11RelayInformation(name = "r")

            override fun get() = doc

            override fun set(info: Nip11RelayInformation) {
                doc = info
            }
        }

    @Test
    fun anExtraMethodIsListedAnsweredAndAdminOnly() =
        runTest {
            var mutations = 0
            var bans = 0
            val server =
                Nip86Server(
                    banStore = BanStore(),
                    infoHolder = info,
                    allowList = setOf(admin),
                    afterMutation = { mutations++ },
                    extraMethods =
                        mapOf(
                            "stats" to { params -> JsonPrimitive("ok ${params.size}") },
                            Nip86Method.BAN_PUBKEY to { _ ->
                                bans++
                                JsonPrimitive(true)
                            },
                        ),
                )

            val listed =
                server
                    .dispatch(admin, Nip86Request(Nip86Method.SUPPORTED_METHODS))
                    .result!!
                    .jsonArray
                    .map { (it as JsonPrimitive).content }
            assertTrue("stats" in listed)
            assertEquals(1, listed.count { it == Nip86Method.BAN_PUBKEY }, "a spec name is not offered twice")

            assertEquals(JsonPrimitive("ok 1"), server.dispatch(admin, Nip86Request("stats", JsonArray(listOf(JsonPrimitive(1))))).result)
            assertEquals(0, mutations, "an extra method is a query")
            assertFalse(server.dispatch(stranger, Nip86Request("stats")).error.isNullOrEmpty())

            val _ = server.dispatch(admin, Nip86Request(Nip86Method.BAN_PUBKEY, JsonArray(listOf(JsonPrimitive(stranger)))))
            assertEquals(0, bans, "the spec's banpubkey still runs, not the extra")
            assertTrue(server.banStore.listBannedPubkeys().any { it.first == stranger })
        }
}
