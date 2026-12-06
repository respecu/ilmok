package com.darkmatter.ilmok

import com.darkmatter.ilmok.agents.ClaudeRunner
import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import kotlinx.coroutines.*
import java.io.File
import kotlin.test.*

class ClaudeRunnerTest {
    private fun runner(mode: String, timeout: Long = 10000): ClaudeRunner {
        val java = File(System.getProperty("java.home"), "bin/java").absolutePath
        val classes = listOf(ClaudeFixture::class.java, Unit::class.java).joinToString(File.pathSeparator) {
            File(it.protectionDomain.codeSource.location.toURI()).absolutePath
        }
        return ClaudeRunner({ listOf(java, "-Dfile.encoding=UTF-8", "-cp", classes, ClaudeFixture::class.java.name, mode) }, timeout)
    }

    @Test fun inputThroughStdinAndNoTools() = runBlocking {
        val title = "특수문자와 공백 $ & | · QA"
        val result = runner("echo").summarize("한 줄 요약", title, "검수 본문")
        assertContains(result, title)
        assertContains(result, "검수 본문")
        assertContains(result, "한 줄 요약")
    }

    @Test fun missingAuthAndTimeoutAreDistinct() = runBlocking {
        val missing = ClaudeRunner({ listOf("ilmok-nonexistent-claude-fixture") })
        assertEquals(Failure.CliMissing, assertFailsWith<AppFailure> { missing.summarize("p", "t", "b") }.reason)
        assertEquals(Failure.CliAuth, assertFailsWith<AppFailure> { runner("auth").summarize("p", "t", "b") }.reason)
        assertEquals(Failure.CliTimeout, assertFailsWith<AppFailure> { runner("hang", 300).summarize("p", "t", "b") }.reason)
    }

    @Test fun conflictingSettingsNeedExplicitChoice() {
        val a = TrackingRule("me", Ref("a", "웹"), ai = true, prompt = "QA 요약")
        val b = a.copy(project = Ref("b", "앱"))
        val both = setOf("a", "b")
        assertEquals(a.prompt, automaticPrompt(listOf(a, b), both))
        assertNull(automaticPrompt(listOf(a, b.copy(ai = false)), both))
        assertNull(automaticPrompt(listOf(a, b.copy(prompt = "다른 지시")), both))
    }
}

object ClaudeFixture {
    @JvmStatic fun main(args: Array<String>) {
        require(File(".").canonicalFile.name.startsWith("ilmok-summary-"))
        require(args[args.indexOf("--tools") + 1].isEmpty())
        require("--strict-mcp-config" in args)
        require(System.getenv("ILMOK_ASANA_TOKEN") == null)
        val input = System.`in`.bufferedReader().readText()
        when (args.first()) {
            "echo" -> System.out.write(input.toByteArray(Charsets.UTF_8))
            "auth" -> { System.err.println("not logged in"); kotlin.system.exitProcess(1) }
            "hang" -> Thread.sleep(30000)
        }
    }
}
