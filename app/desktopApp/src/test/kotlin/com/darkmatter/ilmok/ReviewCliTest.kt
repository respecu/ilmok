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

    private fun runner(agent: ReviewAgent, mode: String): DesktopReviewAgentRunner {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val classpath = listOf(ReviewCliFixture::class.java, Unit::class.java).joinToString(File.pathSeparator) {
            File(it.protectionDomain.codeSource.location.toURI()).absolutePath
        }
        return DesktopReviewAgentRunner({ listOf(java, "-Dfile.encoding=UTF-8", "-cp", classpath,
            ReviewCliFixture::class.java.name, agent.name, mode) }, if (mode == "timeout") 500L else 10_000L)
    }

    private suspend fun run(agent: ReviewAgent, mode: String = "ok"): String =
        runner(agent, mode).review(request, ReviewAttempt(request.id, agent, "독립 검토", 1),
            """{"files":[{"path":"Receipt.kt"}]}""")

    private suspend fun chat(agent: ReviewAgent, mode: String = "chat"): String =
        runner(agent, mode).reply(agent, listOf(AgentChatExchange("이전 질문", "이전 답변")),
            "시장 조사 계획을 정리해 주세요.\n\"가상의 시장\"만 가정합니다.")

    @Test fun eachProviderReadsPinnedDataFromStdinInPrivateDirectory() = runBlocking {
        for (agent in ReviewAgent.entries) assertEquals("검토 결과", run(agent))
    }

    @Test fun antigravityInitWithoutStrictPermissionsGetsNoPrompt() = runBlocking {
        assertEquals(Failure.CliUnsupported, assertFailsWith<AppFailure> { run(ReviewAgent.ANTIGRAVITY, "unsafe-mode") }.reason)
    }

    @Test fun unsupportedVersionsAuthenticationErrorsAndTimeoutAreDistinct() = runBlocking {
        assertEquals(Failure.CliUnsupported, assertFailsWith<AppFailure> { run(ReviewAgent.CODEX, "older") }.reason)
        assertEquals(Failure.CliUnsupported, assertFailsWith<AppFailure> { run(ReviewAgent.CODEX, "sandbox") }.reason)
        assertEquals(Failure.CliAuth, assertFailsWith<AppFailure> { run(ReviewAgent.CLAUDE, "auth") }.reason)
        assertEquals(Failure.CliTimeout, assertFailsWith<AppFailure> { run(ReviewAgent.ANTIGRAVITY, "timeout") }.reason)
    }

    @Test fun textChatUsesOnlyItsConversationAndTheSameCliRestrictions() = runBlocking {
        for (agent in ReviewAgent.entries) assertEquals("계획 답변", chat(agent))
    }

    @Test fun textChatRejectsAntigravityToolActivity() = runBlocking {
        assertEquals(Failure.CliUnsupported,
            assertFailsWith<AppFailure> { chat(ReviewAgent.ANTIGRAVITY, "chat-tool-step") }.reason)
    }
}

object ReviewCliFixture {
    @JvmStatic fun main(args: Array<String>) {
        val (provider, mode) = args.take(2)
        val cwd = File(".").canonicalFile
        val chat = mode.startsWith("chat")
        require(cwd.name.startsWith(if (chat) "ilmok-chat-" else "ilmok-review-"))
        require(System.getenv("ILMOK_ASANA_TOKEN") == null)
        require(args.none { "Receipt.kt" in it || "테스트 제목" in it || "시장 조사" in it || "이전 답변" in it })
        val input = System.`in`.bufferedReader(Charsets.UTF_8)
        when (provider) {
            "CLAUDE" -> {
                require(args[args.indexOf("--tools") + 1] == "")
                require("--safe-mode" in args && "--strict-mcp-config" in args)
            }
            "CODEX" -> {
                require("exec" in args && "--ignore-user-config" in args && "--strict-config" in args)
                require("shell_tool" in args && "permissions.ilmok.network.enabled=false" in args)
                val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
                require(("features.prefer_mxc=true" in args) == windows)
                val escapedPath = cwd.path.replace("\\", "\\\\").replace("\"", "\\\"")
                require("permissions.ilmok.filesystem={\"$escapedPath\"='read'}" in args)
                require(args.last() == "-")
            }
            "ANTIGRAVITY" -> {
                val name = args[args.indexOf("--agent") + 1]
                val definition = cwd.resolve(".agents/agents/$name.md").readText()
                require("inheritCustomizations: false" in definition)
                require("commandExecutionPolicy: \"off\"" in definition)
                require("tools: []" in definition && "excludeDefaultComponents: true" in definition)
                val settingsFile = File(args[args.indexOf("--settings") + 1]).canonicalFile
                require(settingsFile.parentFile == cwd)
                val settings = settingsFile.readText()
                require("\"toolPermission\": \"strict\"" in settings && "\"allowNonWorkspaceAccess\": false" in settings)
                require(listOf("read_file", "write_file", "read_url", "execute_url", "command", "mcp").all { "$it(*)" in settings })
                if (chat) require("Answer the latest question" in definition && "Git snapshot" !in definition)
                if (mode == "timeout") Thread.sleep(30_000)
                val permissionMode = if (mode == "unsafe-mode") "request-review" else "strict"
                val path = cwd.path.replace("\\", "\\\\")
                println("""{"event":"init","init":{"agent":"$name","cwd":"$path","permission_mode":"$permissionMode","tools":["run_command","manage_task","view_file"]}}""")
                System.out.flush()
                if (mode == "unsafe-mode") {
                    require(input.read() == -1)
                    return
                }
            }
        }
        val prompt = input.readText()
        if (chat) {
            require(listOf("history", "question", "answer", "이전 질문", "이전 답변", "시장 조사 계획", "가상의 시장").all { it in prompt })
            require(listOf("repository", "snapshot", "Receipt.kt", "테스트 제목").none { it in prompt })
            require(prompt.lineSequence().count { it.isNotEmpty() } == 1)
        } else {
            require(listOf("테스트 제목", "검토할 본문", "QA 지시", "독립 검토", "Receipt.kt").all { it in prompt })
        }
        when (mode) {
            "older" -> { System.err.println("unknown flag"); kotlin.system.exitProcess(2) }
            "sandbox" -> {
                System.err.println("Windows sandbox cannot enforce split filesystem read restrictions; refusing to run unsandboxed")
                kotlin.system.exitProcess(1)
            }
            "auth" -> { System.err.println("not logged in"); kotlin.system.exitProcess(1) }
        }
        val answer = if (chat) "계획 답변" else "검토 결과"
        if (mode == "chat-tool-step") println("""{"event":"step_update","step_update":{"step_type":"tool","tool_name":"manage_task"}}""")
        val result = if (provider == "ANTIGRAVITY")
            """{"event":"result","result":{"status":"SUCCESS","response":"$answer"}}""" else answer
        System.out.write(result.toByteArray(Charsets.UTF_8))
    }
}
