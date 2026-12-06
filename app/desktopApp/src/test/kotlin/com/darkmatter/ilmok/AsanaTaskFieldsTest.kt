package com.darkmatter.ilmok

import com.darkmatter.ilmok.adapters.asana.AsanaSource
import com.darkmatter.ilmok.application.SyncProject
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.*
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class AsanaTaskFieldsTest {
    private fun task(id: String, fields: String) = """{"gid":"$id","name":"Fixture $id","completed":false,"assignee":{"gid":"me"},
        "memberships":[{"project":{"gid":"p"},"section":null}],"tags":[{"gid":"tag","name":"QA"}],
        "resource_subtype":"default_task","parent":null,"custom_fields":$fields}"""

    @Test fun syncOrdinaryProjectPagesAndRestoreFieldFiltersOffline() = runBlocking {
        val fields = """[
            {"gid":"1","name":"Priority","resource_subtype":"enum","enum_value":{"gid":"h","name":"High"}},
            {"gid":"2","name":"Platforms","resource_subtype":"multi_enum","multi_enum_values":[{"gid":"a","name":"A"},{"gid":"b","name":"B"}]},
            {"gid":"3","name":"Estimate","resource_subtype":"number","number_value":0,"display_value":"0 hours"},
            {"gid":"4","name":"Owner","resource_subtype":"people","people_value":[{"gid":"owner","name":"Fixture"}]},
            {"gid":"5","name":"Target","resource_subtype":"date","date_value":{"date":"2026-12-25"}},
            {"gid":"6","name":"Comment","resource_subtype":"text","text_value":null,"display_value":null},
            {"gid":"7","name":"Computed","resource_subtype":"future","display_value":"Computed value"}]"""
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val paths = CopyOnWriteArrayList<String>()
        val queries = CopyOnWriteArrayList<String>()
        server.createContext("/") { req ->
            paths += req.requestURI.path
            queries += req.requestURI.query
            val second = "offset=next" in req.requestURI.query
            val row = if (second) task("second", "[]") else task("first", fields)
            val next = if (second) "null" else """{"offset":"next"}"""
            val data = """{"data":[$row],"next_page":$next}""".toByteArray()
            req.sendResponseHeaders(200, data.size.toLong())
            req.responseBody.use { it.write(data) }
        }
        val dir = Files.createTempDirectory("ilmok-task-fields")
        val path = dir.resolve("fixture.db")
        val space = Workspace(WorkspaceKey.asana("w"), "Fixture")
        server.start()
        var db = IlmokDatabase.open(path)
        try {
            val dao = db.records()
            dao.signIn(Ref("me", "Fixture"))
            dao.save(TrackingRule("me", Ref("p", "Project"), workspace = space), emptyList())
            AsanaSource("fixture", "http://127.0.0.1:${server.address.port}").use { source ->
                assertTrue(SyncProject(this, source, dao)(dao.project("me", "p")!!.rule()))
            }
            assertEquals(listOf("/projects/p/tasks", "/projects/p/tasks"), paths.toList())
            assertTrue(queries.all { "custom_fields.display_value" in it && "tags.name" in it })
            val view = SavedView("QA", fieldSelections = mapOf("tags" to "tag", "custom:2" to "b", "custom:6" to null))
            dao.saveView("me", view, space.key)
            dao.put(InboxLocation("me", "asana", "w"))
            db.close()
            db = IlmokDatabase.open(path)
            val restored = db.records().desk("me")
            assertEquals(view, restored.views.single())
            val filtered = restored.inbox.filter(view::matches).single()
            assertEquals("first", filtered.id)
            assertEquals(mapOf("h" to "High"), filtered.fields["custom:1"]?.values)
            assertEquals(mapOf("0" to "0 hours"), filtered.fields["custom:3"]?.values)
            assertEquals("Fixture", filtered.fields["custom:4"]?.values?.get("owner"))
            assertEquals("2026-12-25", filtered.fields["custom:5"]?.values?.keys?.single())
            assertEquals("Computed value", filtered.fields["custom:7"]?.values?.values?.single())
            assertTrue(restored.reports.isEmpty())
            assertEquals(2, db.records().seen("me", "p").size)
        } finally { server.stop(0); db.close(); dir.toFile().deleteRecursively() }
    }

    @Test fun restrictedCustomFieldsFallBackToTheSameOrdinaryEndpoint() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val paths = CopyOnWriteArrayList<String>()
        server.createContext("/") { req ->
            paths += req.requestURI.path
            if ("custom_fields" in req.requestURI.query) {
                req.sendResponseHeaders(402, -1); req.close()
            } else {
                val data = """{"data":[${task("1", "null")}]}""".toByteArray()
                req.sendResponseHeaders(200, data.size.toLong())
                req.responseBody.use { it.write(data) }
            }
        }
        server.start()
        try {
            AsanaSource("fixture", "http://127.0.0.1:${server.address.port}").use { source ->
                val issue = source.issues("p").single()
                assertEquals(setOf("tags", "task_type", "subtask"), issue.fields.keys)
                assertEquals(listOf("/projects/p/tasks", "/projects/p/tasks"), paths.toList())
            }
        } finally { server.stop(0) }
    }
}
