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

    @Query("SELECT * FROM ProjectReviewRow WHERE account=:account AND provider=:provider AND workspace=:workspace AND project=:project")
    protected abstract suspend fun reviewSettingsRow(account: String, provider: String, workspace: String, project: String): ProjectReviewRow?
    @Query("""SELECT r.* FROM LocalRepositoryRow r JOIN ProjectRepositoryRow l ON l.repositoryId=r.id
        WHERE l.account=:account AND l.provider=:provider AND l.workspace=:workspace AND l.project=:project
        ORDER BY r.name COLLATE NOCASE, r.id""")
    protected abstract suspend fun reviewRepositories(account: String, provider: String, workspace: String, project: String): List<LocalRepositoryRow>
    @Query("SELECT * FROM LocalRepositoryRow WHERE rootPath=:path")
    protected abstract suspend fun repositoryByPath(path: String): LocalRepositoryRow?
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertRepository(row: LocalRepositoryRow)
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertRepositoryLink(row: ProjectRepositoryRow)
    @Upsert protected abstract suspend fun putReviewSettings(row: ProjectReviewRow)
    @Query("""DELETE FROM ProjectRepositoryRow WHERE account=:account AND provider=:provider AND workspace=:workspace
        AND project=:project AND repositoryId=:repositoryId""")
    protected abstract suspend fun deleteRepositoryLink(account: String, provider: String, workspace: String, project: String, repositoryId: String)

    @Transaction
    open suspend fun reviewSettings(key: ReviewProjectKey): ProjectReviewSettings? = with(key) {
        val tracked = project(account, project) ?: return@with null
        if (!tracked.active || tracked.provider != workspace.provider || tracked.workspaceId != workspace.id) return@with null
        val row = reviewSettingsRow(account, workspace.provider, workspace.id, project) ?: return@with ProjectReviewSettings(key)
        row.settings(reviewRepositories(account, workspace.provider, workspace.id, project).map { it.repository() })
    }

    @Transaction
    open suspend fun linkReviewRepository(key: ReviewProjectKey, repository: LocalRepository): ProjectReviewSettings {
        val settings = reviewSettings(key) ?: throw AppFailure(Failure.ReviewUnavailable)
        insertRepository(LocalRepositoryRow(repository.id, repository.name, repository.rootPath))
        val saved = repositoryByPath(repository.rootPath)?.repository() ?: throw AppFailure(Failure.ReviewRepositoryUnavailable)
        val updated = settings.copy(defaultRepositoryId = settings.defaultRepositoryId ?: saved.id)
        putReviewSettings(ProjectReviewRow.from(updated))
        insertRepositoryLink(ProjectRepositoryRow(key.account, key.workspace.provider, key.workspace.id, key.project, saved.id))
        return reviewSettings(key) ?: throw AppFailure(Failure.ReviewUnavailable)
    }

    @Transaction
    open suspend fun unlinkReviewRepository(key: ReviewProjectKey, repositoryId: String) {
        val settings = reviewSettings(key) ?: throw AppFailure(Failure.ReviewUnavailable)
        if (settings.repositories.none { it.id == repositoryId }) return
        val remaining = settings.repositories.filterNot { it.id == repositoryId }
        val updated = settings.copy(repositories = remaining, defaultRepositoryId =
            settings.defaultRepositoryId?.takeUnless { it == repositoryId } ?: remaining.firstOrNull()?.id)
        deleteRepositoryLink(key.account, key.workspace.provider, key.workspace.id, key.project, repositoryId)
        putReviewSettings(ProjectReviewRow.from(updated))
    }

    @Transaction
    open suspend fun saveReviewSettings(settings: ProjectReviewSettings) {
        val current = reviewSettings(settings.project) ?: throw AppFailure(Failure.ReviewUnavailable)
        if (settings.defaultRepositoryId != null && current.repositories.none { it.id == settings.defaultRepositoryId }) {
            throw AppFailure(Failure.ReviewRepositoryUnavailable)
        }
        putReviewSettings(ProjectReviewRow.from(settings))
    }

    @Query("SELECT * FROM ReviewRequestRow WHERE id=:id")
    protected abstract suspend fun reviewRequestRow(id: String): ReviewRequestRow?
    @Query("SELECT * FROM ReviewAttemptRow WHERE requestId=:id ORDER BY agent, attempt")
    protected abstract suspend fun reviewRequestAttempts(id: String): List<ReviewAttemptRow>
    @Insert protected abstract suspend fun insertReviewRequest(row: ReviewRequestRow)
    @Insert protected abstract suspend fun insertReviewAttempts(rows: List<ReviewAttemptRow>)
    @Query("""SELECT * FROM ReviewRequestRow WHERE account=:account AND provider=:provider
        AND (:issueId IS NULL OR issueId=:issueId) ORDER BY createdAt DESC, id""")
    protected abstract suspend fun reviewRequestRows(account: String, provider: String, issueId: String?): List<ReviewRequestRow>
    @Query("""SELECT a.* FROM ReviewAttemptRow a JOIN ReviewRequestRow r ON r.id=a.requestId
        WHERE r.account=:account AND r.provider=:provider AND (:issueId IS NULL OR r.issueId=:issueId)
        ORDER BY a.agent, a.attempt""")
    protected abstract suspend fun reviewAttemptRows(account: String, provider: String, issueId: String?): List<ReviewAttemptRow>
    @Query("""SELECT * FROM ReviewRequestRow r WHERE account=:account AND provider=:provider
        AND EXISTS (SELECT 1 FROM ReviewAttemptRow a WHERE a.requestId=r.id AND a.state='QUEUED')
        ORDER BY r.createdAt, r.id""")
    protected abstract suspend fun queuedReviewRequests(account: String, provider: String): List<ReviewRequestRow>
    @Query("""SELECT a.* FROM ReviewAttemptRow a JOIN ReviewRequestRow r ON r.id=a.requestId
        WHERE r.account=:account AND r.provider=:provider AND a.state='QUEUED' ORDER BY a.agent""")
    protected abstract suspend fun queuedReviewAttempts(account: String, provider: String): List<ReviewAttemptRow>

    @Transaction
    open suspend fun enqueueReview(request: ReviewRequest, attempts: List<ReviewAttempt>): Boolean {
        val roles = attempts.associate { it.agent to it.role }
        if (roles.size != attempts.size) throw AppFailure(Failure.ReviewInvalidInput)
        val existing = reviewRequestRow(request.id)?.request()
        if (existing != null) {
            val initialRoles = reviewRequestAttempts(request.id).filter { it.attempt == 1 }
                .associate { ReviewAgent.valueOf(it.agent) to it.role }
            if (existing != request.copy(createdAt = existing.createdAt) || initialRoles != roles) {
                throw AppFailure(Failure.ReviewInvalidInput)
            }
            return false
        }
        val settings = reviewSettings(request.project) ?: throw AppFailure(Failure.ReviewUnavailable)
        val planned = buildReview(ReviewDraft(request.id, request.project, request.issueId, request.repository.id,
            request.commitSha, request.input, request.instructions, roles), settings, request.createdAt)
        if (planned.request != request || planned.attempts.toSet() != attempts.toSet()) throw AppFailure(Failure.ReviewInvalidInput)
        insertReviewRequest(ReviewRequestRow.from(request))
        insertReviewAttempts(attempts.map(ReviewAttemptRow::from))
        return true
    }

    @Transaction
    open suspend fun reviewRequest(account: String, provider: String, requestId: String): ReviewHistory? {
        val row = reviewRequestRow(requestId) ?: return null
        if (row.account != account || row.provider != provider) return null
        return ReviewHistory(row.request(), reviewRequestAttempts(requestId).map { it.attempt() })
    }

    @Transaction
    open suspend fun reviewHistory(account: String, provider: String, issueId: String? = null): List<ReviewHistory> {
        val requests = reviewRequestRows(account, provider, issueId)
        if (requests.isEmpty()) return emptyList()
        val attempts = reviewAttemptRows(account, provider, issueId).groupBy { it.requestId }
        return requests.map { ReviewHistory(it.request(), attempts[it.id].orEmpty().map { row -> row.attempt() }) }
    }

    @Transaction
    open suspend fun queuedReviews(account: String, provider: String): List<Pair<ReviewRequest, ReviewAttempt>> {
        val requests = queuedReviewRequests(account, provider)
        if (requests.isEmpty()) return emptyList()
        val attempts = queuedReviewAttempts(account, provider).groupBy { it.requestId }
        return requests.flatMap { row ->
            val request = row.request()
            attempts[row.id].orEmpty().map { request to it.attempt() }
        }
    }

    @Query("""UPDATE ReviewAttemptRow SET state='RUNNING', startedAt=:now
        WHERE requestId=:requestId AND agent=:agent AND attempt=:attempt AND state='QUEUED'
        AND EXISTS (SELECT 1 FROM ReviewRequestRow WHERE id=:requestId AND account=:account AND provider=:provider)""")
    protected abstract suspend fun claimReviewRow(account: String, provider: String, requestId: String, agent: String, attempt: Int, now: Long): Int

    suspend fun claimReview(account: String, provider: String, requestId: String, agent: ReviewAgent, attempt: Int, now: Long) =
        claimReviewRow(account, provider, requestId, agent.name, attempt, now) == 1

    @Query("""UPDATE ReviewAttemptRow SET state=:state, finishedAt=:now, result=:result, failure=:failure
        WHERE requestId=:requestId AND agent=:agent AND attempt=:attempt AND state='RUNNING'
        AND EXISTS (SELECT 1 FROM ReviewRequestRow WHERE id=:requestId AND account=:account AND provider=:provider)""")
    protected abstract suspend fun finishReviewRow(account: String, provider: String, requestId: String, agent: String,
        attempt: Int, now: Long, state: String, result: String?, failure: String?)

    suspend fun finishReview(account: String, provider: String, requestId: String, agent: ReviewAgent, attempt: Int, now: Long,
        result: String? = null, failure: Failure? = null) {
        require((result == null) != (failure == null))
        val state = if (failure == null) ReviewState.SUCCEEDED else ReviewState.FAILED
        finishReviewRow(account, provider, requestId, agent.name, attempt, now, state.name, result, failure?.name)
    }

    @Transaction
    open suspend fun retryReview(account: String, provider: String, requestId: String, agent: ReviewAgent, expectedAttempt: Int): Boolean {
        val history = reviewRequest(account, provider, requestId) ?: return false
        val latest = history.latestAttempts.find { it.agent == agent && it.attempt == expectedAttempt } ?: return false
        val retry = retryReviewAttempt(latest) ?: return false
        val settings = reviewSettings(history.request.project) ?: throw AppFailure(Failure.ReviewUnavailable)
        if (!settings.enabled) throw AppFailure(Failure.ReviewDisabled)
        if (settings.repositories.none { it.id == history.request.repository.id }) throw AppFailure(Failure.ReviewRepositoryUnavailable)
        insertReviewAttempts(listOf(ReviewAttemptRow.from(retry)))
        return true
    }

    @Query("""UPDATE ReviewAttemptRow SET state='INTERRUPTED', finishedAt=:now, failure='ReviewInterrupted' WHERE state='RUNNING'
        AND requestId IN (SELECT id FROM ReviewRequestRow WHERE account=:account AND provider=:provider)""")
    abstract suspend fun recoverReviews(account: String, provider: String, now: Long)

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
        val tracks = projects(a).map { row ->
            val tracked = row.tracked()
            tracked.copy(review = tracked.rule.reviewProjectKey()?.let { reviewSettings(it) })
        }
        val rules = tracks.filter { it.lastSuccess != null }.associate { it.rule.project.id to it.rule }
        val allMemberships = members(a)
        val memberships = allMemberships.filter {
            val rule = rules[it.project] ?: return@filter false
            rule.sections == null || it.section in rule.sections.orEmpty()
        }.groupBy { it.issue }
        val taskRows = tasks(a)
        val inbox = taskRows.mapNotNull { row ->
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
        val assignedIssueIds = taskRows.mapTo(mutableSetOf()) { it.issue }
        val reviewMemberships = allMemberships.filter { it.project in rules && it.issue in assignedIssueIds }
            .groupBy({ it.issue }, { it.project }).mapValues { (_, projects) -> projects.toSet() }
        return Desk(Ref(a, profile.name), tracks, inbox, reports, saved.filter { it.name.isNotEmpty() },
            selected(a, scope.provider, scope.id).orEmpty(), scope, saved.find { it.name.isEmpty() } ?: SavedView(""),
            reviewHistory(a, scope.provider).groupBy { it.request.issueId }, reviewMemberships)
    }
}
