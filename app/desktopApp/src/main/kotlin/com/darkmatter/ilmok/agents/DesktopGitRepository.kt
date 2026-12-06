package com.darkmatter.ilmok.agents

import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.addJsonObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

data class GitReviewSnapshot(val rootPath: String, val displayName: String, val commitSha: String)

data class GitReviewContext(val promptData: String, val fileCount: Int = 0, val isPartial: Boolean = false)

class DesktopGitRepository(
    private val executable: () -> Path? = { installedExecutable("git", System.getenv()) },
) {
    suspend fun inspect(path: String): GitReviewSnapshot = withContext(Dispatchers.IO) {
        val root = validateRoot(path)
        val head = git(root, "rev-parse", "--verify", "HEAD^{commit}", outputLimit = 256)
        val sha = head.stdout.decodeToString().trim()
        if (head.exitCode != 0 || !commitId.matches(sha)) throw AppFailure(Failure.GitNoCommit)
        GitReviewSnapshot(root.toString(), root.fileName?.toString() ?: root.toString(), sha)
    }

    suspend fun readContext(rootPath: String, commitSha: String): GitReviewContext = withContext(Dispatchers.IO) {
        if (!commitId.matches(commitSha)) throw AppFailure(Failure.GitCommitUnavailable)
        val root = validateRoot(rootPath)
        val type = git(root, "cat-file", "-t", commitSha, outputLimit = 256)
        if (type.exitCode != 0 || type.stdout.decodeToString().trim() != "commit") {
            throw AppFailure(Failure.GitCommitUnavailable)
        }

        val tree = git(root, "ls-tree", "-r", "--full-tree", "-l", "-z", commitSha, "--", outputLimit = maxTreeBytes)
        if (tree.exitCode != 0) throw AppFailure(Failure.GitReadFailed)
        val entries = mutableListOf<TrackedTextCandidate>()
        var totalEntries = 0
        var start = 0
        for (index in tree.stdout.indices) {
            if (tree.stdout[index] == 0.toByte()) {
                totalEntries++
                parseTreeRecord(tree.stdout.copyOfRange(start, index).decodeUtf8())?.let(entries::add)
                start = index + 1
            }
        }
        if (!tree.stdoutTruncated && start != tree.stdout.size) throw AppFailure(Failure.GitReadFailed)

        // Read the objects as stored in Git. Worktree files and Git filters never enter the input.
        val selected = mutableListOf<TrackedTextCandidate>()
        var remaining = maxSnapshotBytes
        for (entry in entries.sortedBy { it.priority }) {
            if (selected.size == maxSnapshotFiles) break
            val cost = entry.size + entry.path.encodeToByteArray().size
            if (cost <= remaining) {
                selected.add(entry)
                remaining -= cost
            }
        }
        val files = if (selected.isEmpty()) emptyList() else readBlobs(root, selected)
        val isPartial = tree.stdoutTruncated || files.size != totalEntries
        val data = buildJsonObject {
            put("commitSha", commitSha)
            put("isPartial", isPartial)
            putJsonArray("files") {
                for ((path, content) in files) {
                    addJsonObject {
                        put("path", path)
                        put("content", content)
                    }
                }
            }
        }
        GitReviewContext(data.toString(), files.size, isPartial)
    }

    private suspend fun validateRoot(path: String): Path {
        val directory = try {
            Path.of(path).takeIf(Path::isAbsolute)?.toRealPath()?.takeIf(Files::isDirectory)
        } catch (_: InvalidPathException) {
            null
        } catch (_: IOException) {
            null
        } ?: throw AppFailure(Failure.GitPathUnavailable)
        val result = git(directory, "rev-parse", "--show-toplevel", outputLimit = 32 * 1024)
        val rootName = result.stdout.decodeUtf8()?.removeSuffix("\n")?.removeSuffix("\r")
        if (result.exitCode != 0 || result.stdoutTruncated || rootName.isNullOrEmpty()) {
            throw AppFailure(Failure.GitNotRepository)
        }
        val root = try {
            Path.of(rootName).toRealPath()
        } catch (_: IOException) {
            throw AppFailure(Failure.GitPathUnavailable)
        } catch (_: InvalidPathException) {
            throw AppFailure(Failure.GitPathUnavailable)
        }
        if (root != directory) throw AppFailure(Failure.GitNotRepository)
        return root
    }

    private suspend fun readBlobs(root: Path, entries: List<TrackedTextCandidate>): List<Pair<String, String>> {
        val input = entries.joinToString(separator = "\n", postfix = "\n") { it.objectId }.encodeToByteArray()
        val result = git(root, "cat-file", "--batch", input = input, outputLimit = maxSnapshotBytes + maxSnapshotFiles * 96)
        if (result.exitCode != 0 || result.stdoutTruncated || !result.inputWritten) throw AppFailure(Failure.GitReadFailed)

        val data = ByteArrayInputStream(result.stdout)
        return entries.mapNotNull { entry ->
            val expected = "${entry.objectId} blob ${entry.size}\n".encodeToByteArray()
            if (!data.readNBytes(expected.size).contentEquals(expected)) throw AppFailure(Failure.GitReadFailed)
            val bytes = data.readNBytes(entry.size)
            if (bytes.size != entry.size || data.read() != '\n'.code) throw AppFailure(Failure.GitReadFailed)
            val content = bytes.decodeUtf8()?.takeUnless { text ->
                text.any { it.isISOControl() && it !in "\n\r\t" } || privateKeyHeader.containsMatchIn(text)
            }
            content?.let { entry.path to it }
        }
    }

    private suspend fun git(
        root: Path,
        vararg args: String,
        input: ByteArray = byteArrayOf(),
        outputLimit: Int,
    ): ReviewProcessResult {
        val command = executable()?.toString() ?: throw AppFailure(Failure.GitMissing)
        val builder = ProcessBuilder(listOf(command) + args).directory(root.toFile()).apply {
            replaceEnvironment(System.getenv(), processEnvironment)
            environment().putAll(mapOf(
                "GIT_CONFIG_NOSYSTEM" to "1",
                "GIT_CONFIG_GLOBAL" to if (windowsHost) "NUL" else "/dev/null",
                "GIT_ALLOW_PROTOCOL" to "",
                "GIT_NO_LAZY_FETCH" to "1",
                "GIT_NO_REPLACE_OBJECTS" to "1",
                "GIT_OPTIONAL_LOCKS" to "0",
                "GIT_TERMINAL_PROMPT" to "0",
            ))
        }
        return try {
            captureReviewProcess(builder, input, 15_000, outputLimit) ?: throw AppFailure(Failure.GitReadFailed)
        } catch (_: IOException) {
            throw AppFailure(Failure.GitReadFailed)
        }
    }

    private fun parseTreeRecord(record: String?): TrackedTextCandidate? {
        if (record == null) return null
        val tab = record.indexOf('\t')
        if (tab < 0) return null
        val fields = record.substring(0, tab).split(' ').filter(String::isNotEmpty)
        if (fields.size != 4 || fields[0] !in regularModes || fields[1] != "blob" || !commitId.matches(fields[2])) return null
        val size = fields[3].toIntOrNull()?.takeIf { it in 0..maxFileBytes } ?: return null
        val path = record.substring(tab + 1)
        val parts = path.lowercase().split('/')
        val name = parts.last()
        if (parts.any { it in excludedDirectories } || name in excludedNames || name.substringAfterLast('.') in excludedExtensions ||
            (name.startsWith(".env.") && name != ".env.example")) return null
        val priority = when {
            parts.any { it in dependencyDirectories } -> 3
            parts.any { it in sourceDirectories } -> 0
            name.substringAfterLast('.') in sourceExtensions -> 1
            else -> 2
        }
        return TrackedTextCandidate(fields[2], size, path, priority)
    }

    private data class TrackedTextCandidate(val objectId: String, val size: Int, val path: String, val priority: Int)

    private companion object {
        val commitId = Regex("(?:[a-fA-F0-9]{40}|[a-fA-F0-9]{64})")
        val privateKeyHeader = Regex("-----BEGIN (?:[A-Z0-9-]+ )*PRIVATE KEY-----")
        val regularModes = setOf("100644", "100755")
        val excludedDirectories = setOf(".git", ".idea", ".gradle", ".kotlin", ".cache", ".next", "node_modules", "build", "dist")
        val excludedNames = setOf(".env", ".envrc", ".netrc", ".npmrc", ".pypirc", ".git-credentials", ".dockercfg", "id_rsa", "id_dsa", "id_ecdsa", "id_ed25519")
        val excludedExtensions = setOf("pem", "key", "p12", "pfx", "jks", "keystore", "db", "sqlite", "sqlite3")
        val dependencyDirectories = setOf("vendor", "third_party", "third-party", "deps", "dependencies")
        val sourceDirectories = setOf("src", "source", "sources", "test", "tests", "spec", "specs")
        val sourceExtensions = setOf("kt", "kts", "java", "swift", "go", "rs", "py", "rb", "php", "js", "jsx", "ts", "tsx", "cs", "c", "cpp", "h", "sql")
        const val maxSnapshotFiles = 96
        const val maxSnapshotBytes = 192 * 1024
        const val maxFileBytes = 24 * 1024
        const val maxTreeBytes = 4 * 1024 * 1024
    }
}

private fun ByteArray.decodeUtf8(): String? = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (_: CharacterCodingException) {
    null
}
