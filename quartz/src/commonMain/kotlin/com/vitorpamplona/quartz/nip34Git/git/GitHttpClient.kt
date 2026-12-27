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

import com.vitorpamplona.quartz.nip34Git.patch.GitDiffFile
import com.vitorpamplona.quartz.nip34Git.patch.GitFileChange
import com.vitorpamplona.quartz.nip34Git.patch.LineDiff
import com.vitorpamplona.quartz.nip34Git.patch.ParsedPatch
import com.vitorpamplona.quartz.utils.BinaryHeap
import com.vitorpamplona.quartz.utils.concurrent.PlatformLock
import com.vitorpamplona.quartz.utils.concurrent.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * High-level read-only browser for a git repository served over smart-HTTP.
 *
 * [open] downloads a shallow, blob-less snapshot of the default branch tip (one
 * request fetches the commit and every tree), returning a [GitRepoSnapshot] that
 * can walk directories offline and lazily fetch individual file blobs on demand.
 *
 * [http] makes the requests; requests to a private repository carry [authorization] (GRASP-08).
 * On JVM and Android the class also keeps its older OkHttp constructors.
 */
expect class GitHttpClient(
    http: GitHttpTransport,
    authorization: GitHttpAuth? = null,
) {
    /** A file's history and blame ([GitFileHistory]) over the same connections. */
    val files: GitFileHistory

    /**
     * Connects to [cloneUrl] and loads the tree of [ref] (default: the server's
     * HEAD branch). Only `http(s)` git endpoints are supported.
     *
     * [ref] is looked up as a full ref name (`refs/tags/v1`), then a branch, then a tag, and last,
     * when it is 40 or 64 hex digits, as a commit id. [GitRepoSnapshot.refType] says which it was.
     */
    suspend fun open(
        cloneUrl: String,
        ref: String? = null,
    ): GitRepoSnapshot

    /**
     * Loads up to [depth] commits of history starting at [startCommit] (or the
     * server's HEAD), most recent first. Uses a shallow `tree:0` fetch so only the
     * commit objects come down — no trees or blobs. The shallow boundary caps how
     * far back the log goes.
     */
    suspend fun loadHistory(
        cloneUrl: String,
        startCommit: String?,
        depth: Int = 50,
    ): List<GitCommit>

    /**
     * Computes the diff a pull request introduces: the changes between
     * [baseCommit] (or, when null, the server's HEAD) and [headCommit]. Fetches
     * both commit trees, finds the changed files by oid, batch-fetches the
     * differing blobs and runs a line diff on each. Returns a [ParsedPatch] ready
     * for the same renderer the embedded-patch path uses.
     */
    suspend fun computeDiff(
        cloneUrl: String,
        headCommit: String,
        baseCommit: String?,
    ): ParsedPatch
}

/** What every [GitHttpClient] does, over its [transport]. */
internal class GitRepositoryReader(
    private val transport: GitSmartHttpTransport,
) {
    suspend fun open(
        cloneUrl: String,
        ref: String?,
    ): GitRepoSnapshot {
        require(cloneUrl.startsWith("http://") || cloneUrl.startsWith("https://")) {
            "unsupported git transport (only http/https): $cloneUrl"
        }

        val caps = transport.fetchCapabilities(cloneUrl)
        if (!caps.supportsLsRefs || !caps.supportsFetch) {
            throw GitHttpException("server does not speak git protocol v2 (ls-refs/fetch)")
        }

        val refs = transport.lsRefs(cloneUrl, caps)
        val head = selectHead(refs, ref)
        val wanted =
            when {
                head != null -> {
                    head.targetOid
                }

                ref != null && isObjectId(ref) -> {
                    ref.lowercase()
                }

                else -> {
                    throw GitHttpException(
                        if (ref == null) "could not resolve a branch to browse" else "no branch, tag or commit named $ref",
                        noBranches = ref == null && refs.none { it.name.startsWith("refs/heads/") },
                    )
                }
            }
        val refName = head?.let { it.symrefTarget ?: it.name }
        val refType =
            when {
                refName == null -> GitRefType.COMMIT

                refName.startsWith("refs/heads/") -> GitRefType.BRANCH

                refName.startsWith("refs/tags/") -> GitRefType.TAG

                // A detached HEAD.
                else -> GitRefType.COMMIT
            }
        val branch =
            when {
                head?.symrefTarget != null -> head.symrefTarget.removePrefix("refs/heads/")

                // A commit id, or a tag by its short name: neither is a branch.
                head == null || (refType == GitRefType.TAG && ref != head.name) -> null

                else -> ref?.removePrefix("refs/heads/")
            }

        val branches = refs.mapNotNull { it.name.removePrefix("refs/heads/").takeIf { _ -> it.name.startsWith("refs/heads/") } }.distinct().sorted()
        val tags = refs.mapNotNull { it.name.removePrefix("refs/tags/").takeIf { _ -> it.name.startsWith("refs/tags/") } }.distinct().sorted()

        val pack =
            transport.fetchPack(
                cloneUrl = cloneUrl,
                caps = caps,
                wants = listOf(wanted),
                deepen = 1,
                // When the server can't filter, a shallow fetch already pulls every blob, so the
                // snapshot is fully self-contained and no lazy per-file fetch is needed.
                filter = "blob:none",
            )
        val objects = Packfile.parse(pack)

        val commit = objects[wanted] ?: throw GitHttpException("tip commit $wanted missing from pack")
        if (commit.type != GitObjectType.COMMIT) throw GitHttpException("$wanted is a ${commit.type.header}, not a commit")
        val rootTreeOid =
            GitObjectParser.parseCommitTree(commit.data)
                ?: throw GitHttpException("commit $wanted has no tree")

        val trees = HashMap<String, List<GitTreeEntry>>()
        val blobs = HashMap<String, ByteArray>()
        for ((oid, obj) in objects) {
            when (obj.type) {
                GitObjectType.TREE -> {
                    trees[oid] = GitObjectParser.parseTree(obj.data)
                }

                GitObjectType.BLOB -> {
                    blobs[oid] = obj.data
                }

                else -> {}
            }
        }

        val tipCommit = runCatching { GitObjectParser.parseCommit(wanted, commit.data) }.getOrNull()

        return GitRepoSnapshot(
            cloneUrl = cloneUrl,
            headCommit = wanted,
            branch = branch,
            branches = branches,
            tags = tags,
            rootTreeOid = rootTreeOid,
            trees = trees,
            blobs = blobs,
            transport = transport,
            caps = caps,
            tipCommit = tipCommit,
            refName = refName,
            refType = refType,
        )
    }

    suspend fun loadHistory(
        cloneUrl: String,
        startCommit: String?,
        depth: Int,
    ): List<GitCommit> {
        require(cloneUrl.startsWith("http://") || cloneUrl.startsWith("https://")) {
            "unsupported git transport (only http/https): $cloneUrl"
        }
        val caps = transport.fetchCapabilities(cloneUrl)
        if (!caps.supportsFetch) throw GitHttpException("server does not speak git protocol v2 (fetch)")

        val start =
            startCommit?.takeIf { it.isNotBlank() }
                ?: run {
                    if (!caps.supportsLsRefs) throw GitHttpException("server can't list refs")
                    val refs = transport.lsRefs(cloneUrl, caps)
                    selectHead(refs, null)?.oid ?: throw GitHttpException("could not resolve HEAD")
                }

        val pack =
            transport.fetchPack(
                cloneUrl = cloneUrl,
                caps = caps,
                wants = listOf(start),
                deepen = depth,
                // tree:0 → commits only; if the server can't filter, blob:none still works (we ignore the trees).
                filter = if (caps.supportsFilter) "tree:0" else "blob:none",
            )
        val objects = Packfile.parse(pack)
        val commits = HashMap<String, GitCommit>()
        for (obj in objects.values) {
            if (obj.type == GitObjectType.COMMIT) {
                val commit = GitObjectParser.parseCommit(obj.oid, obj.data)
                commits[commit.oid] = commit
            }
        }

        // Walk parents most-recent-first (like `git log`), bounded by depth and the shallow set.
        val result = ArrayList<GitCommit>()
        val visited = HashSet<String>()
        val frontier = BinaryHeap<GitCommit>(compareByDescending { it.authorTimeSec })
        commits[start]?.let {
            frontier.add(it)
            visited.add(start)
        }
        while (frontier.isNotEmpty() && result.size < depth) {
            val commit = frontier.poll()!!
            result.add(commit)
            for (parent in commit.parents) {
                if (parent !in visited) {
                    commits[parent]?.let {
                        frontier.add(it)
                        visited.add(parent)
                    }
                }
            }
        }
        return result
    }

    suspend fun computeDiff(
        cloneUrl: String,
        headCommit: String,
        baseCommit: String?,
    ): ParsedPatch {
        require(cloneUrl.startsWith("http://") || cloneUrl.startsWith("https://")) {
            "unsupported git transport (only http/https): $cloneUrl"
        }
        val caps = transport.fetchCapabilities(cloneUrl)
        if (!caps.supportsFetch) throw GitHttpException("server does not speak git protocol v2 (fetch)")

        val base =
            baseCommit?.takeIf { it.isNotBlank() }
                ?: run {
                    if (!caps.supportsLsRefs) throw GitHttpException("no merge base and server can't list refs")
                    val refs = transport.lsRefs(cloneUrl, caps)
                    selectHead(refs, null)?.oid ?: throw GitHttpException("could not resolve a base commit")
                }

        // 1. Both commit trees (and, when the server can't filter, every blob too).
        val treePack =
            transport.fetchPack(
                cloneUrl = cloneUrl,
                caps = caps,
                wants = listOf(headCommit, base).distinct(),
                deepen = 1,
                filter = "blob:none",
            )
        val objects = Packfile.parse(treePack)

        val headTreeOid = commitTreeOf(objects, headCommit)
        val baseTreeOid = commitTreeOf(objects, base)
        val trees = HashMap<String, List<GitTreeEntry>>()
        val blobs = HashMap<String, ByteArray>()
        for ((oid, obj) in objects) {
            when (obj.type) {
                GitObjectType.TREE -> {
                    trees[oid] = GitObjectParser.parseTree(obj.data)
                }

                GitObjectType.BLOB -> {
                    blobs[oid] = obj.data
                }

                else -> {}
            }
        }

        val headFiles = collectFiles(trees, headTreeOid)
        val baseFiles = collectFiles(trees, baseTreeOid)

        // 2. Classify changes and gather the blob oids we still need.
        data class Change(
            val path: String,
            val oldOid: String?,
            val newOid: String?,
            val change: GitFileChange,
        )
        val changes = ArrayList<Change>()
        for (path in (headFiles.keys + baseFiles.keys).sorted()) {
            val oldOid = baseFiles[path]
            val newOid = headFiles[path]
            when {
                oldOid == null && newOid != null -> {
                    changes.add(Change(path, null, newOid, GitFileChange.ADD))
                }

                newOid == null && oldOid != null -> {
                    changes.add(Change(path, oldOid, null, GitFileChange.DELETE))
                }

                oldOid != null && newOid != null && oldOid != newOid -> {
                    changes.add(Change(path, oldOid, newOid, GitFileChange.MODIFY))
                }
            }
        }

        val needed = changes.flatMap { listOfNotNull(it.oldOid, it.newOid) }.filter { it !in blobs }.distinct()
        if (needed.isNotEmpty() && caps.supportsFilter) {
            val blobPack = transport.fetchPack(cloneUrl, caps, needed, deepen = null, filter = "blob:none")
            for ((oid, obj) in Packfile.parse(blobPack)) {
                if (obj.type == GitObjectType.BLOB) blobs[oid] = obj.data
            }
        }

        // 3. Line-diff every changed file.
        val files =
            changes.map { change ->
                val oldBytes = change.oldOid?.let { blobs[it] }
                val newBytes = change.newOid?.let { blobs[it] }
                val binary = (oldBytes?.let(::isBinary) == true) || (newBytes?.let(::isBinary) == true)
                val hunks =
                    if (binary) {
                        emptyList()
                    } else {
                        LineDiff.hunks(toLines(oldBytes), toLines(newBytes))
                    }
                GitDiffFile(
                    oldPath = if (change.change == GitFileChange.ADD) null else change.path,
                    newPath = if (change.change == GitFileChange.DELETE) null else change.path,
                    change = change.change,
                    isBinary = binary,
                    hunks = hunks,
                )
            }

        return ParsedPatch(message = "", files = files)
    }

    private fun commitTreeOf(
        objects: Map<String, GitObject>,
        commitOid: String,
    ): String {
        val commit = objects[commitOid] ?: throw GitHttpException("commit $commitOid missing from pack")
        if (commit.type != GitObjectType.COMMIT) throw GitHttpException("$commitOid is not a commit")
        return GitObjectParser.parseCommitTree(commit.data) ?: throw GitHttpException("commit $commitOid has no tree")
    }

    private fun collectFiles(
        trees: Map<String, List<GitTreeEntry>>,
        rootTreeOid: String,
    ): Map<String, String> {
        val out = HashMap<String, String>()

        fun walk(
            treeOid: String,
            prefix: String,
        ) {
            val entries = trees[treeOid] ?: return
            for (entry in entries) {
                val path = if (prefix.isEmpty()) entry.name else "$prefix/${entry.name}"
                when {
                    entry.isFolder -> {
                        walk(entry.oid, path)
                    }

                    // submodule pointers aren't file content
                    entry.isSubmodule -> {}

                    else -> {
                        out[path] = entry.oid
                    }
                }
            }
        }
        walk(rootTreeOid, "")
        return out
    }

    private fun toLines(bytes: ByteArray?): List<String> {
        if (bytes == null || bytes.isEmpty()) return emptyList()
        val text = bytes.decodeToString()
        val parts = text.split("\n")
        return if (text.endsWith("\n")) parts.dropLast(1) else parts
    }

    private fun isBinary(bytes: ByteArray): Boolean {
        val limit = minOf(bytes.size, 8000)
        for (i in 0 until limit) if (bytes[i].toInt() == 0) return true
        return false
    }

    /** Picks the ref to browse: an explicit [ref] if given, otherwise HEAD. */
    private fun selectHead(
        refs: List<GitRef>,
        ref: String?,
    ): GitRef? {
        if (ref != null) {
            return refs.firstOrNull { it.name == ref }
                ?: refs.firstOrNull { it.name == "refs/heads/$ref" }
                ?: refs.firstOrNull { it.name == "refs/tags/$ref" }
        }
        refs.firstOrNull { it.name == "HEAD" }?.let { return it }
        return refs.firstOrNull { it.name == "refs/heads/main" }
            ?: refs.firstOrNull { it.name == "refs/heads/master" }
            ?: refs.firstOrNull { it.name.startsWith("refs/heads/") }
    }

    private fun isObjectId(value: String) = (value.length == 40 || value.length == 64) && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
}

/** What a [GitRepoSnapshot] was opened at. */
enum class GitRefType { BRANCH, TAG, COMMIT }

/** A line of a file that matched a content search: its [path] (segments), 1-based [line] and text. */
class GitContentMatch(
    val path: List<String>,
    val line: Int,
    val text: String,
)

/**
 * An offline-navigable snapshot of a repository tree plus lazy blob access.
 * Directory listings are resolved from the in-memory tree map; file contents are
 * fetched on demand (and cached) unless they were already pulled up-front.
 */
class GitRepoSnapshot(
    val cloneUrl: String,
    val headCommit: String,
    /**
     * The branch's short name, or `refs/tags/<name>` for a tag opened by its full name; null for a
     * commit id and for a tag opened by its short name. [refName] and [refType] say it plainly.
     */
    val branch: String?,
    val branches: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    private val rootTreeOid: String,
    private val trees: Map<String, List<GitTreeEntry>>,
    blobs: Map<String, ByteArray>,
    private val transport: GitSmartHttpTransport,
    private val caps: GitCapabilities,
    /** The tip commit object, parsed up-front so the UI can show it without another fetch. */
    val tipCommit: GitCommit? = null,
    /** The full name of the ref the snapshot is of (`refs/heads/main`, `refs/tags/v1`); null for a commit id. */
    val refName: String? = null,
    /** Whether the snapshot is of a branch, a tag or a commit; null when the maker didn't say. */
    val refType: GitRefType? = null,
) {
    @Deprecated("Kept for binary compatibility.", level = DeprecationLevel.HIDDEN)
    constructor(
        cloneUrl: String,
        headCommit: String,
        branch: String?,
        branches: List<String> = emptyList(),
        tags: List<String> = emptyList(),
        rootTreeOid: String,
        trees: Map<String, List<GitTreeEntry>>,
        blobs: Map<String, ByteArray>,
        transport: GitSmartHttpTransport,
        caps: GitCapabilities,
        tipCommit: GitCommit? = null,
    ) : this(cloneUrl, headCommit, branch, branches, tags, rootTreeOid, trees, blobs, transport, caps, tipCommit, null, null)

    // Read by any coroutine (hasBlob, readBlob's fast path, searchContents) while readBlob writes
    // it: every access holds blobsLock. blobMutex only keeps two readers from fetching one blob.
    private val blobs = HashMap<String, ByteArray>(blobs)
    private val blobsLock = PlatformLock()
    private val blobMutex = Mutex()

    private fun cachedBlob(oid: String): ByteArray? = blobsLock.withLock { blobs[oid] }

    /** Entries at the repository root, folders first. */
    fun rootEntries(): List<GitTreeEntry> = sortForDisplay(trees[rootTreeOid].orEmpty())

    /**
     * Every blob (file) path reachable from the tip tree, depth-first. Folders and submodules
     * are not included. Drives the home screen's language breakdown; the whole tree is already
     * in memory (the snapshot is fetched with `blob:none`, so all trees came down).
     */
    fun walkFileNames(): List<String> {
        val out = ArrayList<String>()
        val stack = ArrayDeque<Pair<String, String>>()
        stack.addLast(rootTreeOid to "")
        val seen = HashSet<String>()
        while (stack.isNotEmpty()) {
            val (treeOid, prefix) = stack.removeLast()
            if (!seen.add(treeOid + "@" + prefix)) continue
            val entries = trees[treeOid] ?: continue
            for (e in entries) {
                if (e.isFolder) {
                    stack.addLast(e.oid to "$prefix${e.name}/")
                } else if (!e.isSubmodule) {
                    out.add("$prefix${e.name}")
                }
            }
        }
        return out
    }

    /**
     * Entries inside the directory at [path] (a list of path segments). Returns
     * null if the path doesn't resolve to a directory.
     */
    fun entriesAt(path: List<String>): List<GitTreeEntry>? {
        var treeOid = rootTreeOid
        for (segment in path) {
            val entry = trees[treeOid]?.firstOrNull { it.name == segment && it.isFolder } ?: return null
            treeOid = entry.oid
        }
        return trees[treeOid]?.let { sortForDisplay(it) }
    }

    /** Resolves the entry of a file (or folder) at the full [path], or null. */
    fun entryAt(path: List<String>): GitTreeEntry? {
        if (path.isEmpty()) return null
        val parent = entriesAt(path.dropLast(1)) ?: return null
        return parent.firstOrNull { it.name == path.last() }
    }

    /**
     * Returns up to [limit] full file paths whose file name contains [query]
     * (case-insensitive), searching the whole tree. Folders are walked but not
     * matched. The tree is fully present (blob-less), so this is offline.
     */
    fun searchFiles(
        query: String,
        limit: Int = 100,
    ): List<List<String>> {
        if (query.isBlank()) return emptyList()
        val needle = query.lowercase()
        val result = ArrayList<List<String>>()

        fun walk(
            treeOid: String,
            prefix: List<String>,
        ) {
            if (result.size >= limit) return
            val entries = trees[treeOid] ?: return
            for (entry in entries) {
                if (result.size >= limit) return
                val path = prefix + entry.name
                if (entry.isFolder) {
                    walk(entry.oid, path)
                } else if (entry.name.lowercase().contains(needle)) {
                    result.add(path)
                }
            }
        }
        walk(rootTreeOid, emptyList())
        return result
    }

    /**
     * Searches the text of every file for [query] (case-insensitive), as `git grep -i -F` would,
     * fetching the blobs [batchSize] at a time so a large repository is never held in memory
     * at once. Files whose names say they are binary ([GitBinaryFiles]) are not fetched; binary
     * files (a NUL byte) and files over [maxFileBytes] are skipped. Each batch is read from the
     * response as it arrives ([GitPackReader]), and a file whose pack entry is over
     * [maxFileBytes] is passed over without being held, so memory follows one file, not a batch.
     * Calls [onProgress] with the files read so far and the total, and stops at [limit] matches.
     */
    suspend fun searchContents(
        query: String,
        limit: Int = 200,
        batchSize: Int = 64,
        maxFileBytes: Int = 1_000_000,
        onProgress: (read: Int, total: Int) -> Unit = { _, _ -> },
    ): List<GitContentMatch> {
        if (query.isBlank()) return emptyList()
        val needle = query.lowercase()
        val files = ArrayList<Pair<List<String>, String>>()

        fun walk(
            treeOid: String,
            prefix: List<String>,
        ) {
            trees[treeOid]?.forEach { entry ->
                val path = prefix + entry.name
                if (entry.isFolder) {
                    walk(entry.oid, path)
                } else if (!entry.isSubmodule && entry.mode != "120000" && !GitBinaryFiles.hasBinaryExtension(entry.name)) {
                    files.add(path to entry.oid)
                }
            }
        }
        walk(rootTreeOid, emptyList())

        // The matching lines of one file's text, at most [cap]; none for a binary or oversized file.
        fun scan(
            data: ByteArray,
            cap: Int,
        ): List<Pair<Int, String>> {
            if (data.size > maxFileBytes || data.contains(0)) return emptyList()
            val found = ArrayList<Pair<Int, String>>()
            for ((index, line) in data.decodeToString().lineSequence().withIndex()) {
                if (found.size >= cap) break
                if (line.lowercase().contains(needle)) found.add(index + 1 to line.trim().take(300))
            }
            return found
        }

        val result = ArrayList<GitContentMatch>()
        var read = 0
        onProgress(0, files.size)
        for (batch in files.chunked(batchSize)) {
            val cap = limit - result.size
            val matches = HashMap<String, List<Pair<Int, String>>>()
            // What another reader of this snapshot already cached (read under its lock: blob() writes it).
            val cached = blobsLock.withLock { batch.mapNotNull { (_, oid) -> blobs[oid]?.let { oid to it } }.toMap() }
            cached.forEach { (oid, data) -> matches[oid] = scan(data, cap) }
            val missing = batch.map { it.second }.filter { it !in cached }.distinct()
            if (missing.isNotEmpty()) {
                val wanted = missing.toHashSet()
                // Only the matching lines stay: a search reads the files once and lets them go.
                val tooLarge = HashSet<String>()
                streamBlobs(missing, maxFileBytes, wanted, matches, tooLarge) { scan(it, cap) }
                // A delta whose base the reader had let go: each alone comes whole, with no delta.
                missing.filter { it !in matches && it !in tooLarge }.forEach { oid ->
                    streamBlobs(listOf(oid), maxFileBytes, wanted, matches, tooLarge) { scan(it, cap) }
                }
            }
            for ((path, oid) in batch) {
                matches[oid]?.forEach { (line, text) -> if (result.size < limit) result.add(GitContentMatch(path, line, text)) }
                if (result.size >= limit) return result
            }
            read += batch.size
            onProgress(read, files.size)
        }
        return result
    }

    /** Fetches [oids] and reads their pack as it arrives, keeping only what [scan] makes of each wanted blob. */
    private suspend fun streamBlobs(
        oids: List<String>,
        maxFileBytes: Int,
        wanted: Set<String>,
        matches: MutableMap<String, List<Pair<Int, String>>>,
        tooLarge: MutableSet<String>,
        scan: (ByteArray) -> List<Pair<Int, String>>,
    ) {
        transport.fetchPackSource(cloneUrl, caps, oids, deepen = null, filter = null) { pack ->
            GitPackReader.read(
                pack,
                maxObjectBytes = maxFileBytes.toLong(),
                retainBytes = 4L * maxFileBytes,
                onSkipped = { oid, reason -> if (oid != null && reason == GitPackSkip.TOO_LARGE) tooLarge.add(oid) },
            ) { obj ->
                if (obj.type == GitObjectType.BLOB && obj.oid in wanted) matches[obj.oid] = scan(obj.data)
            }
        }
    }

    fun hasBlob(oid: String): Boolean = blobsLock.withLock { blobs.containsKey(oid) }

    /** Returns the bytes of a blob, fetching (and caching) it if not already present. */
    suspend fun readBlob(oid: String): ByteArray {
        cachedBlob(oid)?.let { return it }
        return blobMutex.withLock {
            cachedBlob(oid)?.let { return it }
            val pack =
                transport.fetchPack(
                    cloneUrl = cloneUrl,
                    caps = caps,
                    wants = listOf(oid),
                    deepen = null,
                    filter = "blob:none",
                )
            val obj =
                Packfile.parse(pack)[oid]
                    ?: throw GitHttpException("blob $oid missing from fetch response")
            obj.data.also { data -> blobsLock.withLock { blobs[oid] = data } }
        }
    }

    private fun sortForDisplay(entries: List<GitTreeEntry>): List<GitTreeEntry> =
        entries.sortedWith(
            compareByDescending<GitTreeEntry> { it.isFolder }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
        )
}
