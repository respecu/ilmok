package com.darkmatter.ilmok

import com.darkmatter.ilmok.adapters.asana.AsanaSource
import com.darkmatter.ilmok.application.SyncProject
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlin.test.*

class SyncIntegrationTest {
    private val qa = Ref("qa", "검수 요청")
    private val rule = TrackingRule("me", Ref("web", "웹 QA"), setOf("qa"), popup = false, prompt = "QA 요약")
    private fun task(i: Int, owner: String = "me") = """{"gid":"$i","name":"QA $i","completed":false,"assignee":{"gid":"$owner"},"memberships":[{"project":{"gid":"web"},"section":{"gid":"qa","name":"QA"}}]}"""

    @Test fun paginatedSyncFailureOverlapAndRestart() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var changed = false
        var fail = true
        val requests = AtomicInteger()
        val arrived = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        var hold = false
        server.createContext("/") { exchange ->
            val second = exchange.requestURI.query.contains("offset=next")
            val tasks = exchange.requestURI.path.endsWith("/tasks")
            val status = if (tasks && second && fail) 500 else 200
            val rows = when {
                !tasks -> """{"gid":"${if (second) 2 else 1}","name":"목록"}"""
                !second -> {
                    requests.incrementAndGet()
                    if (hold) { arrived.complete(Unit); release.await(5, TimeUnit.SECONDS) }
                    (1..5).joinToString(",") { task(it) }
                }
                changed -> (6..10).joinToString(",") { task(it) }
                else -> (6..8).map { task(it) }.plus(task(9, "other")).joinToString(",")
            }
            val next = if (second) "null" else """{"offset":"next"}"""
            val bytes = """{"data":[$rows],"next_page":$next}""".toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        val path = Files.createTempDirectory("ilmok-test").resolve("desk.db")
        val source = AsanaSource("fixture", "http://127.0.0.1:${server.address.port}")
        var db = IlmokDatabase.open(path)
        try {
            assertEquals(2, source.workspaces().size)
            assertEquals(2, source.projects("workspace").size)
            assertEquals(2, source.sections("web").size)
            val records = db.records()
            records.put(Profile("me", "나"))
            records.save(rule, listOf(qa))
            val saved = records.projects("me").single().rule()
            val sync = SyncProject(CoroutineScope(coroutineContext + SupervisorJob()), source, records)
            assertFails { sync(saved) }
            assertNull(records.projects("me").single().success)
            assertTrue(records.seen("me", "web").isEmpty())
            fail = false
            sync(saved)
            assertEquals(8, records.desk("me").inbox.size)
            assertEquals(0, records.reports("me").size)
            changed = true
            fail = true
            assertFails { sync(saved) }
            assertEquals(8, records.desk("me").inbox.size)
            fail = false
            hold = true
            val before = requests.get()
            val one = async { sync(saved) }
            arrived.await()
            val two = async(start = CoroutineStart.UNDISPATCHED) { sync(saved) }
            release.countDown()
            awaitAll(one, two)
            assertEquals(before + 1, requests.get())
            assertEquals(10, records.desk("me").inbox.size)
            assertEquals("10", records.reports("me").single().issue)
            assertTrue(records.popups("me").isEmpty())
            val view = SavedView("내 QA", mapOf("web" to setOf("qa")))
            records.saveView("me", view)
            db.close()
            db = IlmokDatabase.open(path)
            val restored = db.records()
            repeat(3) { SyncProject(this, source, restored)(saved) }
            val desk = restored.desk("me")
            assertEquals(10, desk.inbox.size)
            assertEquals(1, desk.reports.size)
            assertEquals(view, desk.views.single())
            assertEquals(view.name, desk.selected)
        } finally {
            db.close()
            source.close()
            server.stop(0)
            path.parent.toFile().deleteRecursively()
        }
    }

    @Test fun staleScopeMultiProjectAndDeliveryClaim() = runBlocking {
        val path = Files.createTempDirectory("ilmok-test").resolve("desk.db")
        val db = IlmokDatabase.open(path)
        try {
            val dao = db.records()
            dao.put(Profile("me", "나"))
            dao.save(rule, listOf(qa))
            val obsolete = dao.projects("me").single().rule()
            dao.save(rule.copy(ai = true), listOf(qa))
            assertFalse(dao.commit(obsolete, emptyList()))
            assertNull(dao.projects("me").single().success)
            dao.save(rule.copy(project = Ref("app", "앱"), popup = true, ai = true), listOf(qa))
            val rules = dao.projects("me").map { it.rule() }.sortedBy { it.popup }
            val issue = Issue("multi", "공통 QA", "me", false, rules.associate { it.project.id to qa })
            rules.forEach { dao.commit(it, emptyList()) }
            rules.forEach { dao.commit(it, listOf(issue)) }
            assertEquals(1, dao.desk("me").inbox.size)
            assertEquals(2, dao.desk("me").reports.single().sources.size)
            assertEquals(1, dao.popups("me").size)
            assertEquals(1, dao.claimPopup("me", "multi"))
            assertEquals(0, dao.claimPopup("me", "multi"))
            assertEquals(1, dao.runs("me").size)
            dao.commit(rules.first(), emptyList())
            dao.commit(rules.first(), listOf(issue))
            assertEquals(1, dao.reports("me").size)
            assertTrue(dao.popups("me").isEmpty())
            dao.disable("me", "web")
            assertFalse(dao.commit(rules.first(), emptyList()))
        } finally {
            db.close()
            path.parent.toFile().deleteRecursively()
        }
    }
}
