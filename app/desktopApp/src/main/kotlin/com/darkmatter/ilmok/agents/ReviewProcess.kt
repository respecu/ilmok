package com.darkmatter.ilmok.agents

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal val windowsHost = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)

internal val processEnvironment = setOf(
    "PATH", "SYSTEMROOT", "WINDIR", "TEMP", "TMP", "TMPDIR", "LANG", "LC_ALL", "LC_CTYPE",
)

internal fun ProcessBuilder.replaceEnvironment(source: Map<String, String>, allowed: Set<String>) {
    environment().clear()
    for ((name, value) in source) {
        if (name.uppercase() in allowed) environment()[name] = value
    }
}

internal fun installedExecutable(
    name: String,
    environment: Map<String, String>,
    overrideVariable: String? = null,
    extraDirectories: List<Path> = emptyList(),
): Path? {
    val override = environment.entries.firstOrNull { it.key.equals(overrideVariable, ignoreCase = windowsHost) }?.value
    if (!override.isNullOrBlank()) return absolutePath(override)?.takeIf(::isExecutable)

    val path = environment.entries.firstOrNull { it.key.equals("PATH", ignoreCase = windowsHost) }?.value.orEmpty()
    val directories = path.split(File.pathSeparator).mapNotNull(::absolutePath) + extraDirectories
    val fileName = if (windowsHost) "$name.exe" else name
    return directories.asSequence().map { it.resolve(fileName) }.firstOrNull(::isExecutable)
}

internal fun absolutePath(value: String): Path? = try {
    Path.of(value.trim('"')).takeIf(Path::isAbsolute)
} catch (_: InvalidPathException) {
    null
}

internal fun isExecutable(path: Path): Boolean = Files.isRegularFile(path) && Files.isExecutable(path) &&
    (!windowsHost || path.fileName.toString().endsWith(".exe", ignoreCase = true))

internal data class ReviewProcessResult(
    val exitCode: Int,
    val stdout: ByteArray,
    val stderr: ByteArray,
    val stdoutTruncated: Boolean,
    val inputWritten: Boolean,
    val inputAllowed: Boolean,
)

internal suspend fun captureReviewProcess(
    builder: ProcessBuilder,
    stdin: ByteArray,
    timeoutMs: Long,
    stdoutLimit: Int,
    validateInitialLine: ((String) -> Boolean)? = null,
): ReviewProcessResult? = withContext(Dispatchers.IO) {
    val process = builder.start()
    coroutineScope {
        val gate = CompletableDeferred<Boolean>()
        if (validateInitialLine == null) gate.complete(true)
        val stdout = async {
            process.inputStream.buffered().use { stream ->
                val prefix = if (validateInitialLine == null) byteArrayOf() else stream.readInitialLine()
                if (validateInitialLine != null) gate.complete(validateInitialLine(prefix.decodeToString()))
                stream.capture(stdoutLimit, prefix)
            }
        }
        val stderr = async { process.errorStream.capture(32 * 1024) }
        val input = async {
            try {
                process.outputStream.use {
                    val allowed = gate.await()
                    if (allowed) it.write(stdin)
                    allowed
                }
            } catch (_: IOException) {
                false
            }
        }
        try {
            withTimeoutOrNull(timeoutMs) {
                val exitCode = runInterruptible { process.waitFor() }
                val captured = stdout.await()
                ReviewProcessResult(exitCode, captured.bytes, stderr.await().bytes, captured.truncated, input.await(), gate.await())
            }
        } finally {
            if (process.isAlive) {
                process.descendants().use { children -> children.forEach { it.destroyForcibly() } }
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
            }
        }
    }
}

private data class CapturedStream(val bytes: ByteArray, val truncated: Boolean)

private fun InputStream.readInitialLine(): ByteArray {
    val output = ByteArrayOutputStream()
    while (output.size() < 16 * 1024) {
        val next = read()
        if (next == -1) break
        output.write(next)
        if (next == '\n'.code) break
    }
    return output.toByteArray()
}

private fun InputStream.capture(limit: Int, prefix: ByteArray = byteArrayOf()): CapturedStream = use { stream ->
    val buffer = ByteArray(8 * 1024)
    val output = ByteArrayOutputStream(minOf(buffer.size, limit))
    output.write(prefix, 0, minOf(prefix.size, limit))
    var truncated = prefix.size > limit
    while (true) {
        val size = stream.read(buffer)
        if (size == -1) break
        val keep = minOf(size, limit - output.size())
        if (keep > 0) output.write(buffer, 0, keep)
        if (keep < size) truncated = true
    }
    CapturedStream(output.toByteArray(), truncated)
}
