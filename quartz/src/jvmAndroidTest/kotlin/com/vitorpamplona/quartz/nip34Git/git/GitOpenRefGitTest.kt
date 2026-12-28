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
package com.vitorpamplona.quartz.nip34Git.git

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What [GitHttpClient.open] takes for a ref, over real git: names, annotated tags and commit ids. */
class GitOpenRefGitTest {
    private class Repo(
        val git: GitHttpBackendFixture,
    ) {
        val bare = git.bare("repo")
        val url = bare.second
        val work = git.work(bare.first, "work")
        val http = GitHttpClient(OkHttpGitTransport { git.client })

        fun run(vararg args: String) = git.git(work, *args)

        fun commit(content: String): String {
            File(work, "a.txt").writeText(content)
            run("add", ".")
            run("commit", "-q", "-m", content)
            return run("rev-parse", "HEAD")
        }

        fun open(ref: String?) = runBlocking { http.open(url, ref) }
    }

    private fun withRepo(test: Repo.() -> Unit) =
        GitHttpBackendFixture().use { git ->
            if (git.available) Repo(git).test()
        }

    @Test
    fun tagsOpenByShortAndFullNameAnnotatedOrNot() =
        withRepo {
            val first = commit("one")
            run("tag", "light")
            run("tag", "-a", "v1", "-m", "release")
            val second = commit("two")
            run("push", "-q", "origin", "HEAD:main", "--tags")

            for (name in listOf("light", "v1")) {
                val short = open(name)
                assertEquals(first, short.headCommit, name)
                assertEquals("refs/tags/$name", short.refName)
                assertEquals(GitRefType.TAG, short.refType)
                assertNull(short.branch)

                val full = open("refs/tags/$name")
                assertEquals(first, full.headCommit, name)
                assertEquals(GitRefType.TAG, full.refType)
                // What it always was for a full name.
                assertEquals("refs/tags/$name", full.branch)
            }

            val main = open(null)
            assertEquals(second, main.headCommit)
            assertEquals("main", main.branch)
            assertEquals("refs/heads/main", main.refName)
            assertEquals(GitRefType.BRANCH, main.refType)
            assertEquals("main", open("main").branch)
            assertEquals("main", open("refs/heads/main").branch)
        }

    @Test
    fun commitIdsOpenAndSayWhenTheyNameSomethingElse() =
        withRepo {
            val first = commit("one")
            commit("two")
            run("push", "-q", "origin", "HEAD:main")

            val old = open(first)
            assertEquals(first, old.headCommit)
            assertEquals(GitRefType.COMMIT, old.refType)
            assertNull(old.refName)
            assertNull(old.branch)
            assertEquals(first, open(first.uppercase()).headCommit)

            val tree = run("rev-parse", "HEAD^{tree}")
            val notACommit = assertFailsWith<GitHttpException> { open(tree) }
            assertTrue("tree" in notACommit.message.orEmpty(), notACommit.message)

            val unknown = assertFailsWith<GitHttpException> { open("nope") }
            assertTrue("nope" in unknown.message.orEmpty(), unknown.message)
        }

    /** A branch wins over a tag of the same name, and one named like a commit id over the id. */
    @Test
    fun aBranchWinsOverATagAndACommitId() =
        withRepo {
            val first = commit("one")
            run("tag", "same")
            val second = commit("two")
            run("push", "-q", "origin", "HEAD:main", "HEAD:refs/heads/same", "HEAD:refs/heads/$first", "refs/tags/same")

            assertEquals(second, open("same").headCommit)
            assertEquals(GitRefType.BRANCH, open("same").refType)
            assertEquals(second, open(first).headCommit)
            assertEquals(first, open("refs/tags/same").headCommit)
        }
}
