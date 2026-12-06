package com.darkmatter.ilmok

import com.darkmatter.ilmok.adapters.asana.AsanaSource
import com.darkmatter.ilmok.application.AgentRunner
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.platform.Credentials
import com.darkmatter.ilmok.storage.IlmokDatabase
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlin.test.*

class DesktopPollingTest {
    @Test fun environmentTokenIsSessionOnly() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/users/me") { request ->
            val valid = request.requestHeaders.getFirst("Authorization") == "Bearer fixture-only"
            val bytes = """{"data":{"gid":"temp","name":"QA"}}""".toByteArray()
            request.sendResponseHeaders(if (valid) 200 else 401, bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.start()
        val dir = Files.createTempDirectory("ilmok-env")
        val db = IlmokDatabase.open(dir.resolve("test.db"))
        val keys = object : Credentials {
            override fun save(account: String, token: String) = error("Unexpected credential write")
            override fun get(account: String): String = error("Unexpected credential read")
        }
        val model = DesktopDesk(db, AgentRunner { _, _, _ -> error("Unexpected summary") }, keys,
            { AsanaSource(it, "http://127.0.0.1:${server.address.port}") }, developmentToken = "fixture-only") { _, _ -> }
        try {
            withTimeout(5000) { model.desk.first { it.user?.id == "temp" } }
            assertNull(db.records().activeAccount())
        } finally {
            model.close()
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun pollingWithoutWindowAndIndependentSummaryRetry() = runBlocking {
        val count = AtomicInteger(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun task(i: Int) = """{"gid":"$i","name":"QA $i","completed":false,"assignee":{"gid":"me"},"memberships":[{"project":{"gid":"p"},"section":null}],"notes":"검수 본문"}"""
        server.createContext("/") { request ->
            val data = when (request.requestURI.path) {
                "/users/me" -> """{"gid":"me","name":"테스트 사용자"}"""
                "/projects/p" -> """{"workspace":{"gid":"workspace","name":"Fixture workspace"}}"""
                "/projects/p/tasks" -> (1..count.get()).joinToString(",", "[", "]") { task(it) }
                else -> task(request.requestURI.path.substringAfterLast('/').toInt())
            }
            val bytes = """{"data":$data,"next_page":null}""".toByteArray()
            request.sendResponseHeaders(200, bytes.size.toLong())
            request.responseBody.use { it.write(bytes) }
        }
        server.start()
        val dir = Files.createTempDirectory("ilmok-poll")
        val path = dir.resolve("desk.db")
        val attempts = AtomicInteger()
        val sent = CopyOnWriteArrayList<String>()
        val keys = object : Credentials {
            private var value = ""
            override fun save(account: String, token: String) { value = token }
            override fun get(account: String) = value
        }
        fun open() = DesktopDesk(IlmokDatabase.open(path), AgentRunner { prompt, title, body ->
            if (attempts.incrementAndGet() == 1) error("테스트 CLI 인증 실패")
            "$prompt / $title / $body"
        }, keys, { token -> AsanaSource(token, "http://127.0.0.1:${server.address.port}") }, 100) { r, _ -> sent += r.issue }
        var model = open()
        try {
            withTimeout(15000) {
                model.connect("dummy")
                model.save(TrackingRule("me", Ref("p", "프로젝트"), ai = true, prompt = "QA 요약"), emptyList())
                model.desk.first { it.inbox.size == 1 }
                assertTrue(sent.isEmpty())
                count.set(2)
                val failed = model.desk.first { it.reports.singleOrNull()?.runs?.firstOrNull()?.state == "failed" }
                assertEquals(2, failed.inbox.size)
                while (sent.isEmpty()) delay(10)
                assertEquals(listOf("2"), sent.toList())
                model.summarize("2", "새 지시")
                val done = model.desk.first { it.reports.singleOrNull()?.runs?.firstOrNull()?.state == "done" }
                assertEquals(2, done.reports.single().runs.size)
                assertContains(done.reports.single().runs.first().result.orEmpty(), "새 지시")
                model.read("2")
                model.select("")
                model.close()
                model = open()
                model.desk.first { it.workspaces.singleOrNull()?.key == WorkspaceKey.asana("workspace") && it.inbox.size == 2 && it.reports.single().read }
                model.sync()
                assertEquals(1, sent.size)
                assertEquals(2, attempts.get())
            }
        } finally {
            model.close()
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }
}
