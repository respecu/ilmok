package com.darkmatter.ilmok

import com.darkmatter.ilmok.agents.DesktopAgentConnections
import com.darkmatter.ilmok.agents.ReviewProcessResult
import com.darkmatter.ilmok.agents.loginStatus
import com.darkmatter.ilmok.agents.windowsHost
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.ReviewAgent
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalPathApi::class)
class DesktopAgentConnectionsTest {
    private val java = Path.of(System.getProperty("java.home"), "bin", if (windowsHost) "java.exe" else "java")

    @Test
    fun registrationSurvivesRestartAndOverridesExistingDiscovery() = runBlocking {
        val directory = Files.createTempDirectory("ilmok-agent-fixture-")
        try {
            val file = directory.resolve("agents.properties")
            val environment = mapOf("ILMOK_CLAUDE_PATH" to java.toString())
            val registry = DesktopAgentConnections(file, environment, directory)
            assertTrue(registry.configured().isEmpty())
            assertEquals(listOf(java.toString()), registry.command(ReviewAgent.CLAUDE))

            val missing = directory.resolve("missing executable")
            val claude = AgentConnection(ReviewAgent.CLAUDE, missing.toString())
            val codex = AgentConnection(ReviewAgent.CODEX)
            listOf(claude, codex).map { connection -> async { registry.save(connection) } }.awaitAll()
            val reopened = DesktopAgentConnections(file, environment, directory)
            assertEquals(listOf(claude, codex), reopened.configured())
            assertEquals(AgentConnectionStatus.Missing, reopened.check(ReviewAgent.CLAUDE))
            assertEquals(Failure.CliMissing, assertFailsWith<AppFailure> { reopened.command(ReviewAgent.CLAUDE) }.reason)

            reopened.save(claude.copy(executablePath = null))
            assertEquals(listOf(java.toString()), reopened.command(ReviewAgent.CLAUDE))
            val invalid = assertFailsWith<AppFailure> { reopened.save(claude.copy(executablePath = "relative")) }
            assertEquals(Failure.AgentPathInvalid, invalid.reason)
            assertEquals(listOf(java.toString()), reopened.command(ReviewAgent.CLAUDE))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun windowsStandaloneCodexIsFoundWithoutAnUpdatedPath() {
        if (!windowsHost) return
        val home = Files.createTempDirectory("ilmok-agent-windows-fixture-")
        try {
            val redirectedLocalAppData = Files.createDirectory(home.resolve("RedirectedLocalAppData"))
            val profileBin = Files.createDirectories(home.resolve("AppData/Local/Programs/OpenAI/Codex/bin"))
            val profileCodex = Files.createFile(profileBin.resolve("codex.exe"))
            val registry = DesktopAgentConnections(
                home.resolve("agents.properties"),
                mapOf("LOCALAPPDATA" to redirectedLocalAppData.toString()),
                home,
            )
            assertEquals(listOf(profileCodex.toString()), registry.command(ReviewAgent.CODEX))

            val redirectedBin = Files.createDirectories(redirectedLocalAppData.resolve("Programs/OpenAI/Codex/bin"))
            val redirectedCodex = Files.createFile(redirectedBin.resolve("codex.exe"))
            assertEquals(listOf(redirectedCodex.toString()), registry.command(ReviewAgent.CODEX))
        } finally {
            home.deleteRecursively()
        }
    }

    @Test
    fun unsupportedUsageCommandLeavesSignInUnverified() = runBlocking {
        val directory = Files.createTempDirectory("ilmok-agent-version-fixture-")
        try {
            val registry = DesktopAgentConnections(directory.resolve("agents.properties"), System.getenv(), directory)
            registry.save(AgentConnection(ReviewAgent.ANTIGRAVITY, java.toString()))
            assertEquals(AgentConnectionStatus.SignInUnverified, registry.check(ReviewAgent.ANTIGRAVITY))
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun loginStatusDistinguishesMissingCredentialsFromUnknownResponses() {
        fun result(code: Int, out: String = "", err: String = "") =
            ReviewProcessResult(code, out.encodeToByteArray(), err.encodeToByteArray(), false, true, true)

        assertEquals(AgentConnectionStatus.SignedIn, loginStatus(ReviewAgent.CLAUDE, result(0, """{"loggedIn":true}""")))
        assertEquals(AgentConnectionStatus.SignInRequired, loginStatus(ReviewAgent.CLAUDE, result(1, """{"loggedIn":false}""")))
        assertEquals(AgentConnectionStatus.SignInUnverified, loginStatus(ReviewAgent.CLAUDE, result(0, "Unknown option")))
        assertEquals(AgentConnectionStatus.SignedIn, loginStatus(ReviewAgent.CODEX, result(0)))
        assertEquals(AgentConnectionStatus.SignInRequired, loginStatus(ReviewAgent.CODEX, result(1, err = "Not logged in")))
        assertEquals(AgentConnectionStatus.SignInUnverified, loginStatus(ReviewAgent.CODEX, result(1, err = "Keyring unavailable")))
        val usage = result(0, """{"status":"SUCCESS","usage":{}}""")
        assertEquals(AgentConnectionStatus.SignedIn, loginStatus(ReviewAgent.ANTIGRAVITY, usage))
        assertEquals(AgentConnectionStatus.SignInUnverified, loginStatus(ReviewAgent.ANTIGRAVITY, usage.copy(stdoutTruncated = true)))
        assertEquals(AgentConnectionStatus.SignInUnverified, loginStatus(ReviewAgent.ANTIGRAVITY, result(0, """{"status":"SUCCESS"}""")))
        assertEquals(AgentConnectionStatus.SignInUnverified, loginStatus(ReviewAgent.ANTIGRAVITY, result(1, err = "Network unavailable")))
    }
}
