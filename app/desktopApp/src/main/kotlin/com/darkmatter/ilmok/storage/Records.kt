package com.darkmatter.ilmok.storage

import androidx.room.*
import com.darkmatter.ilmok.application.TrackingStore
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.*
import kotlinx.serialization.json.Json

@Dao
abstract class Records : TrackingStore {
    @Query("SELECT * FROM ProjectRow WHERE account=:a AND active=1 ORDER BY name")
    abstract suspend fun projects(a: String): List<ProjectRow>
    @Query("SELECT * FROM ProjectRow WHERE account=:a AND project=:p")
    abstract suspend fun project(a: String, p: String): ProjectRow?
    @Upsert abstract suspend fun put(row: ProjectRow)
    @Upsert abstract suspend fun put(profile: Profile)
    @Upsert abstract suspend fun put(active: ActiveAccount)
    @Query("SELECT account FROM ActiveAccount WHERE slot=1")
    abstract suspend fun activeAccount(): String?

    @Transaction
    open suspend fun signIn(user: Ref) {
        put(Profile(user.id, user.name))
        put(ActiveAccount(account = user.id))
    }
    @Query("SELECT * FROM Profile WHERE account=:a")
    abstract suspend fun profile(a: String): Profile?
    @Upsert abstract suspend fun put(location: InboxLocation)
    @Upsert abstract suspend fun put(selection: WorkspaceSelection)
    @Query("SELECT * FROM InboxLocation WHERE account=:a")
    abstract suspend fun location(a: String): InboxLocation?
    @Query("SELECT selected FROM WorkspaceSelection WHERE account=:a AND provider=:provider AND workspace=:workspace")
    abstract suspend fun selected(a: String, provider: String, workspace: String): String?
    @Query("UPDATE ProjectRow SET workspaceId=:id, workspaceName=:name WHERE account=:a AND project=:p AND workspaceId IS NULL")
    abstract suspend fun identifyWorkspace(a: String, p: String, id: String, name: String)
    @Query("UPDATE ProjectRow SET active=0, revision=revision+1 WHERE account=:a AND project=:p")
    abstract suspend fun disable(a: String, p: String)
    @Query("UPDATE ProjectRow SET error=:message WHERE account=:a AND project=:p AND revision=:rev AND active=1")
    abstract suspend fun error(a: String, p: String, rev: Long, message: String)
    @Query("SELECT issue FROM Observation WHERE account=:a AND project=:p")
    abstract suspend fun seen(a: String, p: String): List<String>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun observe(rows: List<Observation>)
    @Query("DELETE FROM Membership WHERE account=:a AND project=:p")
    abstract suspend fun clearMembers(a: String, p: String)
    @Insert abstract suspend fun insertMembers(rows: List<Membership>)
    @Upsert abstract suspend fun tasks(rows: List<TaskRow>)
    @Query("DELETE FROM TaskRow WHERE account=:a AND issue IN (:ids)")
    abstract suspend fun unassign(a: String, ids: List<String>)
    @Query("SELECT * FROM TaskRow WHERE account=:a")
    abstract suspend fun tasks(a: String): List<TaskRow>
    @Query("SELECT * FROM Membership WHERE account=:a")
    abstract suspend fun members(a: String): List<Membership>
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun report(row: ReportRow): Long
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun origin(row: Origin)
    @Query("UPDATE ReportRow SET popup='queued' WHERE account=:a AND issue=:id AND popup='none'")
    abstract suspend fun queuePopup(a: String, id: String)
    @Query("UPDATE ReportRow SET popup='claimed' WHERE account=:a AND issue=:id AND popup='queued'")
    abstract suspend fun claimPopup(a: String, id: String): Int
    @Query("SELECT * FROM ReportRow WHERE account=:a AND popup='queued' ORDER BY detected")
    abstract suspend fun popups(a: String): List<ReportRow>
    @Query("SELECT * FROM ReportRow WHERE account=:a ORDER BY detected DESC, issue")
    abstract suspend fun reports(a: String): List<ReportRow>
    @Query("SELECT * FROM Origin WHERE account=:a ORDER BY name")
    abstract suspend fun origins(a: String): List<Origin>
    @Query("UPDATE ReportRow SET isRead=1 WHERE account=:a AND issue=:id")
    abstract suspend fun markRead(a: String, id: String)
    @Upsert abstract suspend fun put(view: ViewRow)
    @Query("SELECT * FROM ViewRow WHERE account=:a AND provider=:provider AND workspace=:workspace ORDER BY name")
    abstract suspend fun views(a: String, provider: String, workspace: String): List<ViewRow>
    @Insert abstract suspend fun enqueue(run: RunRow): Long
    @Query("SELECT EXISTS(SELECT 1 FROM RunRow WHERE account=:account AND issue=:issue AND state IN ('queued', 'running'))")
    abstract suspend fun isSummaryPending(account: String, issue: String): Boolean

    @Transaction
    open suspend fun retrySummary(account: String, issue: String, prompt: String) {
        if (isSummaryPending(account, issue)) throw AppFailure(Failure.SummaryBusy)
        enqueue(RunRow(account = account, issue = issue, prompt = prompt, manual = true))
    }
    @Query("SELECT * FROM RunRow WHERE account=:a ORDER BY id DESC")
    abstract suspend fun runs(a: String): List<RunRow>
    @Query("SELECT * FROM RunRow WHERE account=:a AND state='queued' ORDER BY id LIMIT 1")
    abstract suspend fun nextRun(a: String): RunRow?
    @Query("UPDATE RunRow SET state='running', started=:now WHERE id=:id AND state='queued'")
    abstract suspend fun claimRun(id: Long, now: Long): Int
    @Query("UPDATE RunRow SET state=:state, finished=:now, result=:result WHERE id=:id")
    abstract suspend fun finish(id: Long, state: String, now: Long, result: String)
    @Query("UPDATE RunRow SET state='failed', finished=:now, result=:message WHERE account=:a AND state='running'")
    abstract suspend fun recover(a: String, now: Long, message: String)

    @Transaction
    open suspend fun save(rule: TrackingRule, sections: List<Ref>) {
        val old = project(rule.account, rule.project.id)
        put(ProjectRow(rule.account, rule.project.id, rule.project.name, Json.encodeToString(sections.associate { it.id to it.name }),
            rule.sections?.let { Json.encodeToString(it) }, rule.popup, rule.ai, rule.prompt, (old?.revision ?: 0) + 1,
            success = old?.success.takeIf { old?.active == true }, provider = rule.workspace?.key?.provider ?: old?.provider ?: "asana",
            workspaceId = rule.workspace?.key?.id ?: old?.workspaceId, workspaceName = rule.workspace?.name ?: old?.workspaceName))
    }

    @Transaction
    override suspend fun commit(rule: TrackingRule, issues: List<Issue>): Boolean {
        val a = rule.account
        val p = rule.project.id
        val saved = project(a, p) ?: return false
        if (!saved.active || saved.revision != rule.revision) return false
        val previous = seen(a, p).toSet()
        val snapshot = evaluate(rule, issues, previous, saved.success != null)
        val now = System.currentTimeMillis()
        observe((snapshot.observed - previous).map { Observation(a, p, it, now) })
        clearMembers(a, p)
        // Keep assigned tasks from every section so a scope or view edit can be shown immediately.
        val current = issues.associateBy { it.id }.values
        val assigned = current.filter { it.assignee == a }
        tasks(assigned.map { TaskRow.from(a, it) })
        insertMembers(current.map {
            val section = it.memberships[p]
            Membership(a, p, it.id, section?.id, section?.name)
        })
        (snapshot.observed - assigned.map { it.id }.toSet()).chunked(500).forEach { unassign(a, it) }
        val rules = projects(a).map { it.rule() }
        for (issue in snapshot.candidates) {
            val added = report(ReportRow(a, issue.id, issue.title, issue.due, issue.url, now)) != -1L
            val source = listOfNotNull(rule.project.name, issue.memberships[p]?.name).joinToString(" › ")
            origin(Origin(a, issue.id, p, source))
            if (rule.popup) queuePopup(a, issue.id)
            val prompt = automaticPrompt(rules, issue.memberships.keys + p)
            if (added && prompt != null) enqueue(RunRow(account = a, issue = issue.id, prompt = prompt))
        }
        put(saved.copy(success = now, error = null))
        return true
    }

    @Transaction
    open suspend fun saveView(a: String, view: SavedView, scope: WorkspaceKey = WorkspaceKey.allAsana) {
        put(ViewRow(a, scope.provider, scope.id, view.name, Json.encodeToString(view.projects), view.completed,
            view.due.mode.name, view.due.date, Json.encodeToString(view.providerFilters), Json.encodeToString(view.fieldSelections)))
        put(WorkspaceSelection(a, scope.provider, scope.id, view.name))
    }

    @Transaction
    open suspend fun desk(a: String): Desk {
        val profile = profile(a) ?: return Desk()
        val tracks = projects(a).map { it.tracked() }
        val rules = tracks.filter { it.lastSuccess != null }.associate { it.rule.project.id to it.rule }
        val memberships = members(a).filter {
            val rule = rules[it.project] ?: return@filter false
            rule.sections == null || it.section in rule.sections.orEmpty()
        }.groupBy { it.issue }
        val inbox = tasks(a).mapNotNull { row ->
            val matches = memberships[row.issue] ?: return@mapNotNull null
            Issue(row.issue, row.title, a, row.completed, matches.associate {
                it.project to it.section?.let { id -> Ref(id, it.sectionName.orEmpty()) }
            }, row.due, row.url, row.decodedFields())
        }.sortedBy { it.title }
        val origins = origins(a).groupBy { it.issue }
        val history = runs(a).groupBy { it.issue }
        val reports = reports(a).map {
            Report(Issue(it.issue, it.title, a, false, emptyMap(), it.due, it.url), it.detected, it.isRead,
                origins[it.issue].orEmpty().map { source -> source.name },
                history[it.issue].orEmpty().map { r -> SummaryRun(r.id, r.provider, r.prompt, r.state, r.result, r.started, r.finished) })
        }
        val location = location(a)
        val scope = location?.let { WorkspaceKey(it.provider, it.workspace) }
            ?.takeIf { key -> tracks.any { it.rule.workspace?.key == key } } ?: WorkspaceKey.allAsana
        val saved = views(a, scope.provider, scope.id).map { it.view() }
        return Desk(Ref(a, profile.name), tracks, inbox, reports, saved.filter { it.name.isNotEmpty() },
            selected(a, scope.provider, scope.id).orEmpty(), scope, saved.find { it.name.isEmpty() } ?: SavedView(""))
    }
}
