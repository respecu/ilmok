package com.darkmatter.ilmok

import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.*
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class WorkspaceStorageTest {
    private fun createSchema(connection: SQLiteConnection, version: Int) {
        val schema = requireNotNull(javaClass.getResourceAsStream("/com.darkmatter.ilmok.storage.IlmokDatabase/$version.json"))
            .bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject.getValue("database").jsonObject }
        for (element in schema.getValue("entities").jsonArray) {
            val entity = element.jsonObject
            val table = entity.getValue("tableName").jsonPrimitive.content
            fun create(sql: JsonElement) = connection.execSQL(sql.jsonPrimitive.content.replace("${'$'}{TABLE_NAME}", table))
            create(entity.getValue("createSql"))
            entity["indices"]?.jsonArray?.forEach { create(it.jsonObject.getValue("createSql")) }
        }
        schema.getValue("setupQueries").jsonArray.forEach { connection.execSQL(it.jsonPrimitive.content) }
        connection.execSQL("PRAGMA user_version=$version")
    }

    @Test fun migrateV4PreservesTrackingReportAndSummary() = runBlocking {
        val dir = Files.createTempDirectory("ilmok-v4-review")
        val path = dir.resolve("review.db")
        try {
            BundledSQLiteDriver().open(path.toString()).use { connection ->
                createSchema(connection, 4)
                connection.execSQL("INSERT INTO Profile VALUES ('me','Fixture')")
                connection.execSQL("INSERT INTO ActiveAccount VALUES (1,'me')")
                connection.execSQL("""INSERT INTO ProjectRow VALUES
                    ('me','project','QA','{}',NULL,0,1,'Summary instructions',3,1,10,NULL,'asana','space','Workspace')""")
                connection.execSQL("INSERT INTO Observation VALUES ('me','project','issue',10)")
                connection.execSQL("INSERT INTO ReportRow VALUES ('me','issue','Example issue',NULL,'',10,1,'claimed')")
                connection.execSQL("INSERT INTO RunRow VALUES (1,'me','issue','Claude Code','Summarize',0,'done',10,11,'Example summary')")
            }
            repeat(2) {
                val db = IlmokDatabase.open(path)
                try {
                    val dao = db.records()
                    assertEquals("me", dao.activeAccount())
                    val desk = dao.desk("me")
                    assertEquals(listOf("issue"), dao.seen("me", "project"))
                    val tracked = desk.projects.single()
                    assertEquals(3L, tracked.rule.revision)
                    assertEquals("Summary instructions", tracked.rule.prompt)
                    assertEquals(ProjectReviewSettings(requireNotNull(tracked.rule.reviewProjectKey())), tracked.review)
                    val report = desk.reports.single()
                    assertTrue(report.read)
                    assertEquals(SummaryRun(1, "Claude Code", "Summarize", "done", "Example summary", 10, 11), report.runs.single())
                    assertTrue(desk.reviewHistory.isEmpty())
                    assertTrue(dao.popups("me").isEmpty())
                } finally { db.close() }
            }
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun migrateV5CreatesChatLibraryWithoutLosingAsanaReportOrReview() = runBlocking {
        val directory = Files.createTempDirectory("ilmok-v5-chat")
        val path = directory.resolve("v5.db")
        try {
            BundledSQLiteDriver().open(path.toString()).use { connection ->
                createSchema(connection, 5)
                connection.execSQL("INSERT INTO Profile VALUES ('me','Fixture')")
                connection.execSQL("INSERT INTO ActiveAccount VALUES (1,'me')")
                connection.execSQL("INSERT INTO ReportRow VALUES ('me','issue','Example issue',NULL,'',10,1,'claimed')")
                connection.execSQL("""INSERT INTO ReviewRequestRow VALUES
                    ('review','me','asana','workspace','project','issue','repo','Example repo','/fixture/repo',
                    'example-sha','Example title','Example description','Example instructions',10)""")
                connection.execSQL("""INSERT INTO ReviewAttemptRow VALUES
                    ('review','CODEX','Example role',1,'SUCCEEDED','Example review',NULL,10,11)""")
            }
            val db = IlmokDatabase.open(path)
            try {
                val records = db.records()
                assertEquals("me", records.activeAccount())
                assertTrue(records.desk("me").reports.single().read)
                assertEquals("Example review", records.reviewRequest("me", "asana", "review")?.latestAttempts?.single()?.result)
                val chats = db.agentChatRecords()
                assertTrue(chats.folders().first().isEmpty())
                chats.insert(AgentChatFolderRow("folder", "Planning"))
                assertEquals("Planning", chats.folders().first().single().name)
            } finally { db.close() }
        } finally { directory.toFile().deleteRecursively() }
    }

    @Test fun bothV2ProfilesRestoreTheSameActiveAccount() = runBlocking {
        val dir = Files.createTempDirectory("ilmok-v2-profile")
        try {
            for (earlyBuild in listOf(true, false)) {
                val path = dir.resolve("v2-$earlyBuild.db")
                BundledSQLiteDriver().open(path.toString()).use { connection ->
                    createSchema(connection, 2)
                    if (earlyBuild) {
                        connection.execSQL("ALTER TABLE Profile ADD COLUMN selected TEXT NOT NULL DEFAULT ''")
                        connection.execSQL("UPDATE room_master_table SET identity_hash='b078b633394dbc1403c70eb63b4f05b6' WHERE id=42")
                        connection.execSQL("INSERT INTO Profile VALUES ('me','Fixture','stale'),('other','Other','previous')")
                    } else {
                        connection.execSQL("INSERT INTO Profile VALUES ('me','Fixture')")
                    }
                    connection.execSQL("INSERT INTO ActiveAccount VALUES (1,'me')")
                    connection.execSQL("INSERT INTO ViewRow VALUES ('me','asana','','current','{}',0,'Any','','{}')")
                    connection.execSQL("INSERT INTO WorkspaceSelection VALUES ('me','asana','','current')")
                }
                repeat(2) {
                    val db = IlmokDatabase.open(path)
                    try {
                        val dao = db.records()
                        assertEquals("me", dao.activeAccount())
                        val desk = dao.desk("me")
                        assertEquals("Fixture", desk.user?.name)
                        assertEquals("current", desk.selected)
                        assertEquals("current", desk.views.single().name)
                        if (earlyBuild) assertEquals("previous", dao.selected("other", "asana", ""))
                    } finally { db.close() }
                }
            }
        } finally { dir.toFile().deleteRecursively() }
    }

    @Test fun upgradeAndRestoreIndependentViewsWithoutResettingObservationHistory() = runBlocking {
        val dir = Files.createTempDirectory("ilmok-migrate")
        val path = dir.resolve("workspace.db")
        BundledSQLiteDriver().open(path.toString()).use { connection ->
            createSchema(connection, 1)
            connection.execSQL("INSERT INTO Profile VALUES ('me','Fixture','QA')")
            connection.execSQL("INSERT INTO ActiveAccount VALUES (1,'me')")
            connection.execSQL("""INSERT INTO ViewRow VALUES ('me','QA','{"p":null}',0)""")
            connection.execSQL("INSERT INTO ProjectRow VALUES ('me','p','Project','{}',NULL,0,0,'',1,1,123,NULL)")
            connection.execSQL("INSERT INTO Observation VALUES ('me','p','existing',123)")
            connection.execSQL("INSERT INTO TaskRow VALUES ('me','existing','Fixture',0,NULL,'')")
            connection.execSQL("INSERT INTO Membership VALUES ('me','p','existing',NULL,NULL)")
            connection.execSQL("INSERT INTO ReportRow VALUES ('me','existing','Fixture',NULL,'',123,1,'claimed')")
        }
        var db = IlmokDatabase.open(path)
        try {
            val dao = db.records()
            assertEquals("me", dao.activeAccount())
            val legacy = dao.desk("me")
            assertEquals("QA", legacy.selected)
            assertEquals(SavedView("QA", mapOf("p" to null)), legacy.views.single())
            assertEquals("existing", legacy.inbox.single().id)
            assertTrue(legacy.reports.single().read)
            val west = WorkspaceKey.asana("west")
            val east = WorkspaceKey.asana("east")
            dao.identifyWorkspace("me", "p", west.id, "West")
            val oldRule = dao.project("me", "p")!!.rule()
            dao.save(oldRule.copy(project = Ref("q", "Project"), workspace = Workspace(east, "East")), emptyList())
            val query = SavedView("QA", due = DueFilter(DueMode.Before, "2027-01-01"), providerFilters = mapOf("tags.any" to "123"))
            dao.saveView("me", query, west)
            dao.saveView("me", SavedView("QA", completed = true), east)
            dao.saveView("me", SavedView("QA", providerFilters = mapOf("jql" to "status = Open")), WorkspaceKey("jira", west.id))
            dao.saveView("other", SavedView("QA"), west)
            dao.put(InboxLocation("me", "asana", west.id))
            db.close()
            db = IlmokDatabase.open(path)
            val restored = db.records()
            val desk = restored.desk("me")
            assertEquals(west, desk.workspace)
            assertEquals("QA", desk.selected)
            assertEquals(query.copy(providerFilters = emptyMap(), fieldSelections = mapOf("tags" to "123")), desk.views.single())
            assertEquals("existing", desk.workspaceInbox(west).single().id)
            assertTrue(desk.workspaceInbox(east).isEmpty())
            assertEquals(listOf("existing"), restored.seen("me", "p"))
            assertEquals(123L, restored.project("me", "p")!!.success)
            restored.put(InboxLocation("me", "asana", east.id))
            assertEquals(true, restored.desk("me").views.single().completed)
        } finally { db.close(); dir.toFile().deleteRecursively() }
    }
}
