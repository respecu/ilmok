package com.darkmatter.ilmok.storage

import androidx.room.*
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.darkmatter.ilmok.domain.*
import kotlinx.serialization.json.Json
import java.nio.file.Path

@Entity(primaryKeys = ["account", "project"])
data class ProjectRow(
    val account: String, val project: String, val name: String, val available: String, val selection: String?,
    val popup: Boolean, val ai: Boolean, val prompt: String, val revision: Long,
    val active: Boolean = true, val success: Long? = null, val error: String? = null,
) {
    fun rule() = TrackingRule(account, Ref(project, name), selection?.let { Json.decodeFromString<Set<String>>(it) }, popup, ai, prompt, revision)
    fun tracked() = Tracked(rule(), Json.decodeFromString<Map<String, String>>(available).map { Ref(it.key, it.value) }, success, error)
}

@Entity(primaryKeys = ["account", "project", "issue"])
data class Observation(val account: String, val project: String, val issue: String, val firstSeen: Long)

@Entity(primaryKeys = ["account", "project", "issue"])
data class Membership(val account: String, val project: String, val issue: String, val section: String?, val sectionName: String?)

@Entity(primaryKeys = ["account", "issue"])
data class TaskRow(val account: String, val issue: String, val title: String, val completed: Boolean, val due: String?, val url: String)

@Entity(primaryKeys = ["account", "issue"])
data class ReportRow(val account: String, val issue: String, val title: String, val due: String?, val url: String,
    val detected: Long, val isRead: Boolean = false, val popup: String = "none")

@Entity(primaryKeys = ["account", "issue", "project"])
data class Origin(val account: String, val issue: String, val project: String, val name: String)

@Entity(primaryKeys = ["account", "name"])
data class ViewRow(val account: String, val name: String, val projects: String, val completed: Boolean?)

@Entity
data class Profile(@PrimaryKey val account: String, val name: String, val selected: String = "")

@Entity
data class ActiveAccount(@PrimaryKey val slot: Int = 1, val account: String)

@Entity(indices = [Index("account", "issue")])
data class RunRow(@PrimaryKey(autoGenerate = true) val id: Long = 0, val account: String, val issue: String,
    val provider: String = "Claude Code", val prompt: String, val manual: Boolean = false, val state: String = "queued",
    val started: Long? = null, val finished: Long? = null, val result: String? = null)

@Database(entities = [ProjectRow::class, Observation::class, TaskRow::class, Membership::class, ReportRow::class,
    Origin::class, ViewRow::class, Profile::class, ActiveAccount::class, RunRow::class], version = 1, exportSchema = true)
abstract class IlmokDatabase : RoomDatabase() {
    abstract fun records(): Records
    companion object {
        fun open(path: Path) = Room.databaseBuilder<IlmokDatabase>(path.toAbsolutePath().toString())
            .setDriver(BundledSQLiteDriver()).build()
    }
}
