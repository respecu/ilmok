package com.darkmatter.ilmok.storage

import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.asana.AsanaFields
import kotlinx.serialization.json.*
import java.nio.file.Path

@Entity(primaryKeys = ["account", "project"])
data class ProjectRow(
    val account: String, val project: String, val name: String, val available: String, val selection: String?,
    val popup: Boolean, val ai: Boolean, val prompt: String, val revision: Long,
    val active: Boolean = true, val success: Long? = null, val error: String? = null,
    @ColumnInfo(defaultValue = "'asana'") val provider: String = "asana",
    val workspaceId: String? = null, val workspaceName: String? = null,
) {
    fun rule() = TrackingRule(account, Ref(project, name), selection?.let { Json.decodeFromString<Set<String>>(it) }, popup, ai, prompt, revision,
        workspaceId?.let { Workspace(WorkspaceKey(provider, it), workspaceName ?: it) })
    fun tracked() = Tracked(rule(), Json.decodeFromString<Map<String, String>>(available).map { Ref(it.key, it.value) }, success, error)
}

@Entity(primaryKeys = ["account", "project", "issue"])
data class Observation(val account: String, val project: String, val issue: String, val firstSeen: Long)

@Entity(primaryKeys = ["account", "project", "issue"])
data class Membership(val account: String, val project: String, val issue: String, val section: String?, val sectionName: String?)

@Entity(primaryKeys = ["account", "issue"])
data class TaskRow(val account: String, val issue: String, val title: String, val completed: Boolean, val due: String?, val url: String,
    @ColumnInfo(defaultValue = "'{}'") val fields: String = "{}") {
    fun decodedFields() = Json.parseToJsonElement(fields).jsonObject.mapValues { (_, entry) ->
        val obj = entry.jsonObject
        IssueField(obj.getValue("name").jsonPrimitive.content, Json.decodeFromJsonElement<Map<String, String>>(obj.getValue("values")))
    }

    companion object {
        fun from(account: String, issue: Issue): TaskRow {
            val fields = buildJsonObject {
                issue.fields.forEach { (key, field) ->
                    putJsonObject(key) {
                        put("name", field.name)
                        put("values", Json.encodeToJsonElement(field.values))
                    }
                }
            }
            return TaskRow(account, issue.id, issue.title, issue.completed, issue.due, issue.url, fields.toString())
        }
    }
}

@Entity(primaryKeys = ["account", "issue"])
data class ReportRow(val account: String, val issue: String, val title: String, val due: String?, val url: String,
    val detected: Long, val isRead: Boolean = false, val popup: String = "none")

@Entity(primaryKeys = ["account", "issue", "project"])
data class Origin(val account: String, val issue: String, val project: String, val name: String)

@Entity(primaryKeys = ["account", "provider", "workspace", "name"])
data class ViewRow(val account: String, val provider: String, val workspace: String, val name: String, val projects: String,
    val completed: Boolean?, val dueMode: String, val dueDate: String, val filters: String,
    @ColumnInfo(defaultValue = "'{}'") val fieldSelections: String = "{}") {
    fun view(): SavedView {
        val view = SavedView(name, Json.decodeFromString(projects), completed, DueFilter(DueMode.valueOf(dueMode), dueDate),
            Json.decodeFromString(filters), Json.decodeFromString(fieldSelections))
        return if (provider == "asana") AsanaFields.restore(view) else view
    }
}

@Entity
data class InboxLocation(@PrimaryKey val account: String, val provider: String, val workspace: String)

@Entity(primaryKeys = ["account", "provider", "workspace"])
data class WorkspaceSelection(val account: String, val provider: String, val workspace: String, val selected: String)

@Entity
data class Profile(@PrimaryKey val account: String, val name: String)

@Entity
data class ActiveAccount(@PrimaryKey val slot: Int = 1, val account: String)

@Entity(indices = [Index("account", "issue")])
data class RunRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val account: String, val issue: String,
    val provider: String = "Claude Code", val prompt: String, val manual: Boolean = false, val state: String = "queued",
    val started: Long? = null, val finished: Long? = null, val result: String? = null)

@Database(entities = [ProjectRow::class, Observation::class, TaskRow::class, Membership::class, ReportRow::class,
    Origin::class, ViewRow::class, Profile::class, ActiveAccount::class, RunRow::class, InboxLocation::class,
    WorkspaceSelection::class], version = 4, exportSchema = true)
abstract class IlmokDatabase : RoomDatabase() {
    abstract fun records(): Records
    companion object {
        fun open(path: Path) = Room.databaseBuilder<IlmokDatabase>(path.toAbsolutePath().toString())
            .addMigrations(migrateWorkspaces, migrateProfileSelection, migrateTaskFields).setDriver(BundledSQLiteDriver()).build()

        private val migrateTaskFields = object : Migration(3, 4) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE TaskRow ADD COLUMN fields TEXT NOT NULL DEFAULT '{}'")
                connection.execSQL("ALTER TABLE ViewRow ADD COLUMN fieldSelections TEXT NOT NULL DEFAULT '{}'")
            }
        }

        private val migrateWorkspaces = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) = with(connection) {
                execSQL("ALTER TABLE ProjectRow ADD COLUMN provider TEXT NOT NULL DEFAULT 'asana'")
                execSQL("ALTER TABLE ProjectRow ADD COLUMN workspaceId TEXT")
                execSQL("ALTER TABLE ProjectRow ADD COLUMN workspaceName TEXT")
                execSQL("ALTER TABLE ViewRow RENAME TO LegacyView")
                execSQL("""CREATE TABLE ViewRow (account TEXT NOT NULL, provider TEXT NOT NULL, workspace TEXT NOT NULL,
                    name TEXT NOT NULL, projects TEXT NOT NULL, completed INTEGER, dueMode TEXT NOT NULL, dueDate TEXT NOT NULL,
                    filters TEXT NOT NULL, PRIMARY KEY(account,provider,workspace,name))""")
                execSQL("""INSERT INTO ViewRow SELECT account,'asana','',name,projects,completed,'Any','','{}' FROM LegacyView""")
                execSQL("DROP TABLE LegacyView")
                execSQL("CREATE TABLE InboxLocation (account TEXT NOT NULL PRIMARY KEY, provider TEXT NOT NULL, workspace TEXT NOT NULL)")
                execSQL("""CREATE TABLE WorkspaceSelection (account TEXT NOT NULL, provider TEXT NOT NULL, workspace TEXT NOT NULL,
                    selected TEXT NOT NULL, PRIMARY KEY(account,provider,workspace))""")
                execSQL("INSERT INTO WorkspaceSelection SELECT account,'asana','',selected FROM Profile")
                execSQL("ALTER TABLE Profile DROP COLUMN selected")
            }
        }

        private val migrateProfileSelection = object : Migration(2, 3) {
            override fun migrate(connection: SQLiteConnection) {
                // Early v2 desktop builds retained Profile.selected after introducing per-workspace selections.
                val legacySelection = connection.prepare("SELECT 1 FROM pragma_table_info('Profile') WHERE name='selected'")
                    .use { it.step() }
                if (legacySelection) {
                    connection.execSQL("""INSERT OR IGNORE INTO WorkspaceSelection(account,provider,workspace,selected)
                        SELECT account,'asana','',selected FROM Profile""")
                    connection.execSQL("ALTER TABLE Profile DROP COLUMN selected")
                }
            }
        }
    }
}
