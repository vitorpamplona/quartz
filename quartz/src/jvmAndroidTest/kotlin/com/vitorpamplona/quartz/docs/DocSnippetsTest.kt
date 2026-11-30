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
package com.vitorpamplona.quartz.docs

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Keeps the docs that people and agents copy code from honest: every Kotlin code block in
 * [docFiles] must appear, line for line, in one of the compiled sample files of this `docs`
 * package, so an example that stops compiling against Quartz fails the build.
 *
 * The samples are one file per doc: `ReadmeSamples.kt` (root README.md) and `AgentSkillSamples.kt`
 * (the agent skill Quartz ships for its dependents) here in jvmAndroidTest; `ClientDocSamples.kt`,
 * `RelayDocSamples.kt` and `ModuleReadmeSamples.kt` (quartz/CLIENT.md, RELAY.md, README.md) in
 * jvmTest, whose classpath has Ktor; and Android-only code in androidHostTest's
 * `ReadmeAndroidSamples.kt`. Every `.kt` file in those three `docs` folders counts.
 *
 * How a block is matched:
 * - Indentation and the blank lines around a block are ignored, so a sample can wrap a fragment
 *   (a lone statement, a member function) in a function or class that declares what it uses.
 *   The rest of the block's lines must appear contiguously, in order.
 * - The block's `import` lines may sit anywhere in it: they are checked as a set against the
 *   imports of the sample file that holds the rest of the block.
 * - A block whose info string mentions `gradle` (```` ```kotlin build.gradle.kts ````,
 *   ```` ```kotlin settings.gradle.kts ````) is a build script and is skipped.
 * - ```` ```kotlin no-compile ```` skips a block on purpose. It is for code that is deliberately
 *   wrong (an anti-pattern shown as what not to write) or that cannot be built against Quartz at
 *   all (Compose UI), never for a block that stopped compiling: fix that block instead.
 */
class DocSnippetsTest {
    private val repoRoot: File =
        generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .firstOrNull { File(it, "settings.gradle.kts").isFile && File(it, "README.md").isFile }
            ?: error("Could not find the repository root from ${System.getProperty("user.dir")}")

    private val skillReferences = "quartz/agent-skill/quartz/references"

    private val docFiles: List<String> =
        listOf(
            "README.md",
            "quartz/README.md",
            "quartz/CLIENT.md",
            "quartz/RELAY.md",
            "quartz/agent-skill/quartz/SKILL.md",
        ) +
            File(repoRoot, skillReferences)
                .listFiles { file -> file.extension == "md" }
                .orEmpty()
                .map { "$skillReferences/${it.name}" }
                .sorted()

    private val sampleDirs =
        listOf(
            "quartz/src/jvmAndroidTest/kotlin/com/vitorpamplona/quartz/docs",
            "quartz/src/jvmTest/kotlin/com/vitorpamplona/quartz/docs",
            "quartz/src/androidHostTest/kotlin/com/vitorpamplona/quartz/docs",
        )

    private class Sample(
        val path: String,
        val lines: List<String>,
        val imports: Set<String>,
    )

    private class Block(
        val doc: String,
        val line: Int,
        val imports: List<String>,
        val code: List<String>,
    ) {
        val firstLine get() = code.firstOrNull { it.isNotEmpty() } ?: imports.firstOrNull().orEmpty()
    }

    private fun normalize(lines: List<String>): List<String> = lines.map { it.trim() }.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }

    private fun isImport(line: String) = line.startsWith("import ")

    private fun List<String>.containsRun(run: List<String>): Boolean = run.isNotEmpty() && windowed(run.size).any { it == run }

    private fun samples(): List<Sample> =
        sampleDirs
            .flatMap { dir ->
                File(repoRoot, dir)
                    .listFiles { file -> file.extension == "kt" && file.name != "DocSnippetsTest.kt" }
                    .orEmpty()
                    .map { "$dir/${it.name}" }
            }.sorted()
            .map { path ->
                val lines = normalize(File(repoRoot, path).readLines())
                Sample(path, lines, lines.filter(::isImport).toSet())
            }

    private fun kotlinBlocks(doc: String): List<Block> {
        val markdown = File(repoRoot, doc).readLines()
        val blocks = mutableListOf<Block>()
        var start = -1
        var checked = false
        val code = mutableListOf<String>()
        markdown.forEachIndexed { index, line ->
            val trimmed = line.trim()
            if (start < 0) {
                if (trimmed.startsWith("```")) {
                    val info =
                        trimmed
                            .removePrefix("```")
                            .trim()
                            .split(' ')
                            .filter { it.isNotEmpty() }
                    val language = info.firstOrNull()
                    start = index
                    checked =
                        (language == "kt" || language == "kotlin") &&
                        info.none { it.contains("gradle") || it == "no-compile" }
                    code.clear()
                }
            } else if (trimmed == "```") {
                if (checked) {
                    val lines = normalize(code)
                    blocks.add(Block(doc, start + 1, lines.filter(::isImport), normalize(lines.filterNot(::isImport))))
                }
                start = -1
            } else {
                code.add(line)
            }
        }
        return blocks
    }

    /** Why [block] isn't compiled by any of [samples], or null when one of them holds it. */
    private fun problem(
        block: Block,
        samples: List<Sample>,
    ): String? {
        val holders = samples.filter { block.code.isEmpty() || it.lines.containsRun(block.code) }
        if (holders.isEmpty()) return "no sample file holds it"
        if (holders.any { it.imports.containsAll(block.imports) }) return null
        val closest = holders.minBy { (block.imports - it.imports).size }
        return "${closest.path} lacks its imports ${block.imports - closest.imports}"
    }

    @Test
    fun everyDocKotlinBlockIsCompiled() {
        val samples = samples()
        assertTrue(samples.isNotEmpty(), "Found no sample files in $sampleDirs")

        val missingDocs = docFiles.filterNot { File(repoRoot, it).isFile }
        assertTrue(missingDocs.isEmpty(), "Docs moved or deleted: $missingDocs. Update DocSnippetsTest.docFiles.")

        val blocks = docFiles.flatMap(::kotlinBlocks)
        assertTrue(blocks.isNotEmpty(), "Found no Kotlin code blocks in $docFiles")

        val failures =
            blocks.mapNotNull { block ->
                problem(block, samples)?.let { "  ${block.doc}:${block.line} `${block.firstLine}`: $it" }
            }
        if (failures.isNotEmpty()) {
            fail(
                "${failures.size} Kotlin code block(s) in the docs are not compiled by any sample file:\n" +
                    failures.joinToString("\n") +
                    "\nPut the code in that doc's sample file (in ${sampleDirs.joinToString()}; " +
                    "wrap a fragment in a function that declares what it uses), fix it until it compiles " +
                    "against the current API, run ./gradlew spotlessApply, and copy the formatted lines " +
                    "back into the doc. A block that must not compile (a deliberate anti-pattern, or code " +
                    "Quartz cannot build, like Compose UI) is marked ```kotlin no-compile instead.",
            )
        }
    }
}
