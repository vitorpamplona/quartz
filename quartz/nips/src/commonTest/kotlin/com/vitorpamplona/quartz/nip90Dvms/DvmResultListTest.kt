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
package com.vitorpamplona.quartz.nip90Dvms

import com.vitorpamplona.quartz.nip90Dvms.contentDiscoveryResponse.DvmContentDiscoveryResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.contentSearch.DvmContentSearchResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.peopleSearch.DvmPeopleSearchResponseEvent
import com.vitorpamplona.quartz.nip90Dvms.userDiscoveryResponse.DvmUserDiscoveryResponseEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame

/**
 * The four NIP-90 result lists come from the event's `content`: [innerTags] derives them, and
 * the deprecated `events` / `people` vars it replaces return the same data.
 */
class DvmResultListTest {
    private val dvm = "99bb5591c9116600f845107d31f9b59e2f7c7e09a1ff802e84f1d43da557ca64"
    private val someone = "7d7ffd720b907fe597a7f454afe02f2dc1eca440baa029e9117b1c3209839377"
    private val other = "460c25e682fda7832b52d1f22d3d22b3176d972f60dcdc3212ed8c92ef85065c"
    private val note = "b1791d7fc9ae3d38966568c257ffb3a02cbf8394cdb4805bc70f64fc3c0b6879"
    private val address = "30023:$someone:my-article"
    private val id = "00".repeat(32)
    private val sig = "00".repeat(64)

    private val noteResults = """[["e","$note","wss://relay.damus.io/"],["a","$address"],["p","$someone"]]"""
    private val peopleResults = """[["p","$someone"],["e","$note"],["p","$other","wss://nos.lol/"]]"""

    private fun contentDiscovery(content: String = noteResults) = DvmContentDiscoveryResponseEvent(id, dvm, 1700000000, emptyArray(), content, sig)

    private fun contentSearch(content: String = noteResults) = DvmContentSearchResponseEvent(id, dvm, 1700000000, emptyArray(), content, sig)

    private fun peopleSearch(content: String = peopleResults) = DvmPeopleSearchResponseEvent(id, dvm, 1700000000, emptyArray(), content, sig)

    private fun userDiscovery(content: String = peopleResults) = DvmUserDiscoveryResponseEvent(id, dvm, 1700000000, emptyArray(), content, sig)

    @Test
    fun innerTagsReadTheResultsFromContent() {
        assertEquals(listOf(note, address), contentDiscovery().innerTags())
        assertEquals(listOf(note, address), contentSearch().innerTags())
        assertEquals(listOf(someone, other), peopleSearch().innerTags())
        assertEquals(listOf(someone, other), userDiscovery().innerTags())
    }

    @Test
    fun innerTagsAreParsedOnce() {
        val discovery = contentDiscovery()
        assertSame(discovery.innerTags(), discovery.innerTags())
        val search = contentSearch()
        assertSame(search.innerTags(), search.innerTags())
        val people = peopleSearch()
        assertSame(people.innerTags(), people.innerTags())
        val users = userDiscovery()
        assertSame(users.innerTags(), users.innerTags())
    }

    @Test
    fun malformedContentHasNoResults() {
        assertEquals(emptyList(), contentDiscovery("not json").innerTags())
        assertEquals(emptyList(), contentSearch("").innerTags())
        assertEquals(emptyList(), peopleSearch("{").innerTags())
        assertEquals(emptyList(), userDiscovery("[]").innerTags())
    }

    // The deprecated vars are the replacement's shims: read before innerTags() ever ran, they
    // return the same data, which is what makes `ReplaceWith("innerTags()")` a safe rewrite.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedVarsReturnTheSameDataBeforeAnyRead() {
        assertEquals(listOf(note, address), contentDiscovery().events)
        assertEquals(listOf(note, address), contentSearch().events)
        assertEquals(listOf(someone, other), peopleSearch().people)
        assertEquals(listOf(someone, other), userDiscovery().people)
    }

    @Test
    @Suppress("DEPRECATION")
    fun deprecatedVarsReturnTheSameDataAfterARead() {
        val discovery = contentDiscovery()
        assertSame(discovery.innerTags(), discovery.events)
        val search = contentSearch()
        assertSame(search.innerTags(), search.events)
        val people = peopleSearch()
        assertSame(people.innerTags(), people.people)
        val users = userDiscovery()
        assertSame(users.innerTags(), users.people)
    }

    // Until 3.0.0 removes the setters, a value set through one still wins, as it did in 2.x.
    @Test
    @Suppress("DEPRECATION")
    fun deprecatedSettersStillOverrideTheResults() {
        val discovery = contentDiscovery()
        discovery.events = listOf(other)
        assertEquals(listOf(other), discovery.innerTags())
        assertEquals(listOf(other), discovery.events)

        val search = contentSearch()
        search.events = listOf(other)
        assertEquals(listOf(other), search.innerTags())

        val people = peopleSearch()
        people.people = listOf(note)
        assertEquals(listOf(note), people.innerTags())

        val users = userDiscovery()
        users.people = listOf(note)
        assertEquals(listOf(note), users.innerTags())

        // Setting null clears the override: the results come from content again.
        users.people = null
        assertEquals(listOf(someone, other), users.innerTags())
    }
}
