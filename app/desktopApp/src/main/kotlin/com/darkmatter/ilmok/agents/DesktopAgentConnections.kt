package com.darkmatter.ilmok.agents

import com.darkmatter.ilmok.AgentConnection
import com.darkmatter.ilmok.AgentConnections
import com.darkmatter.ilmok.AgentConnectionStatus
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.ReviewAgent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Properties
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively

internal class DesktopAgentConnections(
    private val file: Path,
    private val environment: Map<String, String> = System.getenv(),
    private val home: Path = Path.of(System.getProperty("user.home")),
) : AgentConnections {
    private val writes = Mutex()

    override suspend fun configured(): List<AgentConnection> = withContext(Dispatchers.IO) {
        val settings = load()
        ReviewAgent.entries.mapNotNull { agent ->
            settings.getProperty(agent.name)?.let { AgentConnection(agent, it.ifEmpty { null }) }
        }
    }

    override suspend fun save(connection: AgentConnection): AgentConnection = withContext(Dispatchers.IO) {
        val path = connection.executablePath?.trim()?.ifEmpty { null }?.let {
            absolutePath(it)?.toString() ?: throw AppFailure(Failure.AgentPathInvalid)
        }
        writes.withLock {
            val settings = load()
            settings.setProperty(connection.agent.name, path.orEmpty())
            try {
                write(settings)
            } catch (_: IOException) {
                throw AppFailure(Failure.AgentSettingsWrite)
            }
        }
        connection.copy(executablePath = path)
    }

    fun command(agent: ReviewAgent): List<String> =
        listOf(executable(agent)?.toString() ?: throw AppFailure(Failure.CliMissing))

    @OptIn(ExperimentalPathApi::class)
    override suspend fun check(agent: ReviewAgent): AgentConnectionStatus = withContext(Dispatchers.IO) {
        val binary = executable(agent) ?: return@withContext AgentConnectionStatus.Missing
        val directory = Files.createTempDirectory("ilmok-agent-check-")
        try {
            val version = probe(binary, listOf("--version"), directory, processEnvironment)
            if (version?.exitCode != 0) return@withContext AgentConnectionStatus.Unresponsive
            val auth = when (agent) {
                ReviewAgent.CLAUDE -> listOf("auth", "status")
                ReviewAgent.CODEX -> listOf("login", "status")
                ReviewAgent.ANTIGRAVITY -> listOf("usage", "--json")
            }
            val timeoutMs = if (agent == ReviewAgent.ANTIGRAVITY) 10_000L else 5_000L
            val result = probe(binary, auth, directory, agentEnvironment(agent), timeoutMs)
                ?: return@withContext AgentConnectionStatus.SignInUnverified
            loginStatus(agent, result)
        } finally {
            directory.deleteRecursively()
        }
    }

    private suspend fun probe(
        binary: Path,
        arguments: List<String>,
        directory: Path,
        allowed: Set<String>,
        timeoutMs: Long = 5_000L,
    ): ReviewProcessResult? {
        val builder = ProcessBuilder(listOf(binary.toString()) + arguments).directory(directory.toFile())
        builder.replaceEnvironment(environment, allowed)
        return try {
            captureReviewProcess(builder, byteArrayOf(), timeoutMs, 16 * 1024)
        } catch (_: IOException) {
            null
        }
    }

    private fun executable(agent: ReviewAgent): Path? {
        val path = load().getProperty(agent.name).orEmpty()
        if (path.isNotEmpty()) return absolutePath(path)?.takeIf(::isExecutable)
        return findAgentExecutable(agent, environment, home)
    }

    private fun load(): Properties = Properties().apply {
        try {
            Files.newInputStream(file).use { load(it) }
        } catch (_: NoSuchFileException) {
            clear()
        } catch (_: IOException) {
            throw AppFailure(Failure.AgentSettingsRead)
        } catch (_: IllegalArgumentException) {
            throw AppFailure(Failure.AgentSettingsRead)
        }
    }

    private fun write(settings: Properties) {
        val directory = Files.createDirectories(file.parent)
        val pending = Files.createTempFile(directory, "agents-", ".tmp")
        try {
            Files.newOutputStream(pending).use { settings.store(it, null) }
            try {
                Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(pending)
        }
    }
}

internal fun loginStatus(agent: ReviewAgent, result: ReviewProcessResult): AgentConnectionStatus {
    val signedIn = when (agent) {
        ReviewAgent.CLAUDE -> {
            if (result.stdoutTruncated || result.exitCode !in 0..1) null
            else runCatching {
                Json.parseToJsonElement(result.stdout.decodeToString()).jsonObject["loggedIn"]?.jsonPrimitive?.booleanOrNull
            }.getOrNull()?.takeIf { it == (result.exitCode == 0) }
        }
        ReviewAgent.CODEX -> when {
            result.exitCode == 0 -> true
            result.exitCode == 1 && sequenceOf(result.stdout, result.stderr).any {
                it.decodeToString().lineSequence().any { line -> line.trim().equals("Not logged in", ignoreCase = true) }
            } -> false
            else -> null
        }
        ReviewAgent.ANTIGRAVITY -> {
            if (result.exitCode != 0 || result.stdoutTruncated) null
            else runCatching {
                val usage = Json.parseToJsonElement(result.stdout.decodeToString()).jsonObject
                true.takeIf { usage["status"]?.jsonPrimitive?.content == "SUCCESS" && usage["usage"] is JsonObject }
            }.getOrNull()
        }
    }
    return when (signedIn) {
        true -> AgentConnectionStatus.SignedIn
        false -> AgentConnectionStatus.SignInRequired
        null -> AgentConnectionStatus.SignInUnverified
    }
}

internal fun agentEnvironment(agent: ReviewAgent): Set<String> =
    processEnvironment + setOf("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "XDG_CONFIG_HOME", "XDG_DATA_HOME",
        "DBUS_SESSION_BUS_ADDRESS", "XDG_RUNTIME_DIR") + when (agent) {
        ReviewAgent.CLAUDE -> setOf("CLAUDE_CONFIG_DIR")
        ReviewAgent.CODEX -> setOf("CODEX_HOME", "SYSTEMDRIVE")
        ReviewAgent.ANTIGRAVITY -> emptySet()
    }

internal fun defaultAgentCommand(agent: ReviewAgent): List<String> {
    val binary = findAgentExecutable(agent, System.getenv(), Path.of(System.getProperty("user.home")))
        ?: throw AppFailure(Failure.CliMissing)
    return listOf(binary.toString())
}

private fun findAgentExecutable(agent: ReviewAgent, environment: Map<String, String>, home: Path): Path? {
    val (name, override) = when (agent) {
        ReviewAgent.CLAUDE -> "claude" to "ILMOK_CLAUDE_PATH"
        ReviewAgent.CODEX -> "codex" to "ILMOK_CODEX_PATH"
        ReviewAgent.ANTIGRAVITY -> "agy" to "ILMOK_ANTIGRAVITY_PATH"
    }
    val directories = buildList {
        add(home.resolve(".local/bin"))
        if (agent == ReviewAgent.CODEX && windowsHost) {
            val localAppData = environment["LOCALAPPDATA"]?.let(::absolutePath)
            localAppData?.let { add(it.resolve("Programs/OpenAI/Codex/bin")) }
            add(home.resolve("AppData/Local/Programs/OpenAI/Codex/bin"))
        }
        if (agent == ReviewAgent.ANTIGRAVITY) environment["LOCALAPPDATA"]?.let {
            add(Path.of(it, "agy", "bin"))
            add(Path.of(it, "antigravity-cli", "bin"))
        }
        if (agent == ReviewAgent.CLAUDE) environment["APPDATA"]?.let { add(Path.of(it, "npm/node_modules/@anthropic-ai/claude-code/bin")) }
    }
    return installedExecutable(name, environment, override, directories)
}
