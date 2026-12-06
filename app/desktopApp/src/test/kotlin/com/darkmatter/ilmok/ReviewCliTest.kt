package com.darkmatter.ilmok

import com.darkmatter.ilmok.agents.DesktopReviewAgentRunner
import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import java.io.File
import kotlin.test.*
import kotlinx.coroutines.runBlocking

class ReviewCliTest {
    private val request = ReviewRequest("fixture", ReviewProjectKey("me", WorkspaceKey.asana("ws"), "qa"), "issue",
        LocalRepository("repo", "Checkout", "/fixture/checkout"), "a".repeat(40),
        ReviewIssueInput("테스트 제목", "검토할 본문"), "QA 지시", 1L)

    private suspend fun run(agent: ReviewAgent, mode: String = "ok"): String {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val classpath = listOf(ReviewCliFixture::class.java, Unit::class.java).joinToString(File.pathSeparator) {
            File(it.protectionDomain.codeSource.location.toURI()).absolutePath
        }
        val cli = DesktopReviewAgentRunner({ listOf(java, "-Dfile.encoding=UTF-8", "-cp", classpath,
            ReviewCliFixture::class.java.name, agent.name, mode) }, if (mode == "timeout") 500L else 10_000L)
        return cli.review(request, ReviewAttempt(request.id, agent, "독립 검토", 1), """{"files":[{"path":"Receipt.kt"}]}""")
    }

    @Test fun eachProviderReadsPinnedDataFromStdinInPrivateDirectory() = runBlocking {
        for (agent in ReviewAgent.entries) assertEquals("검토 결과", run(agent))
    }

    @Test fun unsafeAntigravityInitGetsNoPrompt() = runBlocking {
        assertEquals(Failure.CliUnsupported, assertFailsWith<AppFailure> { run(ReviewAgent.ANTIGRAVITY, "extra-tool") }.reason)
    }

    @Test fun unsupportedVersionsAuthenticationErrorsAndTimeoutAreDistinct() = runBlocking {
        assertEquals(Failure.CliUnsupported, assertFailsWith<AppFailure> { run(ReviewAgent.CODEX, "older") }.reason)
        assertEquals(Failure.CliAuth, assertFailsWith<AppFailure> { run(ReviewAgent.CLAUDE, "auth") }.reason)
        assertEquals(Failure.CliTimeout, assertFailsWith<AppFailure> { run(ReviewAgent.ANTIGRAVITY, "timeout") }.reason)
    }
}

object ReviewCliFixture {
    @JvmStatic fun main(args: Array<String>) {
        val (provider, mode) = args.take(2)
        val cwd = File(".").canonicalFile
        require(cwd.name.startsWith("ilmok-review-"))
        require(System.getenv("ILMOK_ASANA_TOKEN") == null)
        require(args.none { "Receipt.kt" in it || "테스트 제목" in it })
        val input = System.`in`.bufferedReader(Charsets.UTF_8)
        when (provider) {
            "CLAUDE" -> {
                require(args[args.indexOf("--tools") + 1] == "")
                require("--safe-mode" in args && "--strict-mcp-config" in args)
            }
            "CODEX" -> {
                require("exec" in args && "--ignore-user-config" in args && "--strict-config" in args)
                require("shell_tool" in args && "permissions.ilmok.network.enabled=false" in args)
                require(args.last() == "-")
            }
            "ANTIGRAVITY" -> {
                val name = args[args.indexOf("--agent") + 1]
                require("inheritCustomizations: false" in cwd.resolve(".agents/agents/$name.md").readText())
                if (mode == "timeout") Thread.sleep(30_000)
                val tools = if (mode == "extra-tool") "[\"run_command\"]" else "[\"send_message\"]"
                val path = cwd.path.replace("\\", "\\\\")
                println("""{"event":"init","init":{"agent":"$name","cwd":"$path","tools":$tools}}""")
                System.out.flush()
                if (mode == "extra-tool") {
                    require(input.read() == -1)
                    return
                }
            }
        }
        val prompt = input.readText()
        require(listOf("테스트 제목", "검토할 본문", "QA 지시", "독립 검토", "Receipt.kt").all { it in prompt })
        when (mode) {
            "older" -> { System.err.println("unknown flag"); kotlin.system.exitProcess(2) }
            "auth" -> { System.err.println("not logged in"); kotlin.system.exitProcess(1) }
        }
        val result = if (provider == "ANTIGRAVITY")
            """{"event":"result","result":{"status":"SUCCESS","response":"검토 결과"}}""" else "검토 결과"
        System.out.write(result.toByteArray(Charsets.UTF_8))
    }
}
