package com.darkmatter.ilmok.agents

import com.darkmatter.ilmok.application.*
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

private fun claudeCommand(): List<String> {
    System.getenv("ILMOK_CLAUDE_PATH")?.takeIf { it.isNotBlank() }?.let { return listOf(it) }
    val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
    val exe = if (windows) "claude.exe" else "claude"
    val dirs = System.getenv("PATH").orEmpty().split(File.pathSeparator).filter(String::isNotBlank).map { Path.of(it) }
    val native = Path.of(System.getProperty("user.home"), ".local", "bin")
    val npm = System.getenv("APPDATA")?.let { Path.of(it, "npm", "node_modules", "@anthropic-ai", "claude-code", "bin") }
    return listOf((dirs + listOfNotNull(native, npm)).map { it.resolve(exe) }.firstOrNull { Files.isExecutable(it) }?.toString() ?: exe)
}

class ClaudeRunner(
    private val command: () -> List<String> = ::claudeCommand,
    private val timeoutMs: Long = 120_000,
) : AgentRunner {
    override suspend fun summarize(prompt: String, title: String, body: String): String = withContext(Dispatchers.IO) {
        val directory = Files.createTempDirectory("ilmok-summary-").toFile()
        try {
            val args = command() + listOf("-p", "--output-format", "text", "--safe-mode", "--tools", "",
                "--disallowedTools", "*", "--strict-mcp-config", "--disable-slash-commands", "--no-session-persistence")
            val process = try { ProcessBuilder(args).directory(directory).apply {
                environment().remove("ILMOK_ASANA_TOKEN")
            }.start() }
                catch (e: IOException) { throw AppFailure(Failure.CliMissing) }
            coroutineScope {
                val out = async { process.inputStream.readBounded() }
                val err = async { process.errorStream.readBounded() }
                val input = async {
                    try {
                        process.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write("$prompt\n\nTitle\n$title\n\nDescription\n$body\n") }
                        true
                    } catch (_: IOException) { false }
                }
                try {
                    val exited = withTimeoutOrNull(timeoutMs) { runInterruptible { process.waitFor() } }
                        ?: throw AppFailure(Failure.CliTimeout)
                    val result = out.await().trim()
                    val diagnostic = (err.await() + " " + result).lowercase()
                    if (exited != 0) {
                        if (listOf("login", "log in", "logged in", "unauthorized", "authentication", "api key", "401").any { it in diagnostic })
                            throw AppFailure(Failure.CliAuth)
                        throw AppFailure(Failure.CliExit, exited.toString())
                    }
                    if (!input.await()) throw AppFailure(Failure.CliEmpty)
                    result.ifBlank { throw AppFailure(Failure.CliEmpty) }
                } finally {
                    if (process.isAlive) {
                        process.descendants().use { children -> children.forEach { it.destroyForcibly() } }
                        process.destroyForcibly()
                        process.waitFor(2, TimeUnit.SECONDS)
                    }
                }
            }
        } finally { directory.deleteRecursively() }
    }

    private fun InputStream.readBounded(): String = bufferedReader(Charsets.UTF_8).use { reader ->
        val chunk = CharArray(4096)
        buildString {
            while (true) {
                val read = reader.read(chunk)
                if (read < 0) break
                val keep = minOf(read, 65536 - length)
                if (keep > 0) appendRange(chunk, 0, keep)
            }
        }
    }
}
