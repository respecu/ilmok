package com.darkmatter.ilmok

import com.darkmatter.ilmok.adapters.asana.AsanaSource
import com.darkmatter.ilmok.agents.DesktopReviewAgentRunner
import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.*
import com.darkmatter.ilmok.platform.*
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DesktopDesk(
    private val db: IlmokDatabase,
    private val agent: AgentRunner,
    private val credentials: Credentials = SystemCredentials,
    private val sourceFor: (String) -> AsanaSource = { AsanaSource(it) },
    private val pollMillis: Long = 60_000L,
    private val developmentToken: String? = null,
    private val reviewRunner: CodeReviewRunner = DesktopReviewAgentRunner(),
    override val agentConnections: AgentConnections? = null,
    chatRunner: AgentChatRunner? = null,
    private val notify: suspend (ReportRow, String) -> Unit,
) : DeskActions, AutoCloseable {
    private val dao = db.records()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e ->
        status.value = AppFailure(Failure.Operation)
    })
    override val agentChat: AgentChatLibrary? = chatRunner?.let { DesktopAgentChat(db.agentChatRecords(), it, scope) }
    private val switching = Mutex()
    private val account = MutableStateFlow("")
    val desk = MutableStateFlow(Desk())
    val status = MutableStateFlow<AppFailure?>(null)
    private class Session(val account: String, val source: AsanaSource, val scope: CoroutineScope, val sync: SyncProject,
        val reviews: DesktopReviews)
    @Volatile private var current: Session? = null

    init {
        scope.launch {
            account.collectLatest { id ->
                if (id.isEmpty()) return@collectLatest
                db.invalidationTracker.createFlow("Profile", "ProjectRow", "TaskRow", "Membership", "ReportRow", "Origin",
                    "ViewRow", "RunRow", "InboxLocation", "WorkspaceSelection", "LocalRepositoryRow", "ProjectReviewRow",
                    "ProjectRepositoryRow", "ReviewRequestRow", "ReviewAttemptRow").collect {
                    desk.value = dao.desk(id)
                }
            }
        }
        scope.launch {
            switching.withLock {
                if (current != null) return@withLock
                if (!developmentToken.isNullOrBlank()) {
                    val source = sourceFor(developmentToken)
                    try {
                        val user = source.me()
                        dao.put(Profile(user.id, user.name))
                        activate(user.id, source)
                        return@withLock
                    } catch (e: CancellationException) { source.close(); throw e }
                    catch (e: Exception) { source.close(); status.value = e as? AppFailure ?: AppFailure(Failure.Network) }
                }
                val id = try {
                    dao.activeAccount()
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    status.value = AppFailure(Failure.LocalDatabaseRead)
                    return@withLock
                } ?: return@withLock
                account.value = id
                val token = try { credentials.get(id) }
                catch (_: Exception) {
                    status.value = AppFailure(Failure.CredentialRead)
                    return@withLock
                }
                activate(id, sourceFor(token))
            }
        }
    }

    override suspend fun connect(token: String) = withContext(Dispatchers.IO) {
        switching.withLock {
            val source = sourceFor(token)
            try {
                val user = source.me()
                try { credentials.save(user.id, token) }
                catch (e: Exception) { throw AppFailure(Failure.CredentialWrite) }
                dao.signIn(user)
                activate(user.id, source)
                status.value = null
            } catch (e: Throwable) { source.close(); throw e }
        }
    }

    private suspend fun activate(id: String, source: AsanaSource) {
        current?.let { old -> old.scope.coroutineContext.job.cancelAndJoin(); old.source.close() }
        val sessionScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext.job))
        val session = Session(id, source, sessionScope, SyncProject(sessionScope, source, dao),
            DesktopReviews(id, source, db, reviewRunner))
        current = session
        account.value = id
        dao.recover(id, System.currentTimeMillis(), getString(Res.string.interrupted))
        sessionScope.launch { session.reviews.processQueue() }
        sessionScope.launch {
            val polling = mutableMapOf<TrackingRule, Job>()
            db.invalidationTracker.createFlow("ProjectRow").map { dao.projects(id).map { it.rule() }.toSet() }
                .distinctUntilChanged().collect { rules ->
                    (polling.keys - rules).forEach { polling.remove(it)?.cancel() }
                    (rules - polling.keys).forEach { rule ->
                        polling[rule] = sessionScope.launch {
                            var pause = pollMillis
                            while (isActive) {
                                val success = poll(session, rule)
                                delay(if (success) pollMillis else pause)
                                pause = if (success) pollMillis else (pause * 2).coerceAtMost(900_000L)
                            }
                        }
                    }
                }
        }
        sessionScope.launch {
            db.invalidationTracker.createFlow("ReportRow").collect {
                for (r in dao.popups(id)) {
                    if (dao.claimPopup(id, r.issue) == 1) {
                        val origin = dao.origins(id).firstOrNull { it.issue == r.issue }?.name.orEmpty()
                        try { notify(r, origin) } catch (e: Exception) { status.value = AppFailure(Failure.Popup) }
                    }
                }
            }
        }
        sessionScope.launch {
            db.invalidationTracker.createFlow("RunRow").collect {
                while (isActive) {
                    val run = dao.nextRun(id) ?: break
                    if (dao.claimRun(run.id, System.currentTimeMillis()) != 1) continue
                    try {
                        val result = SummarizeIssue(source, agent)(id, run.issue, run.prompt, run.manual) {
                            dao.projects(id).map { it.rule() }
                        }
                        dao.finish(run.id, "done", System.currentTimeMillis(), result)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { dao.finish(run.id, "failed", System.currentTimeMillis(), describe(e)) }
                }
            }
        }
    }

    private suspend fun session() = switching.withLock { current ?: throw AppFailure(Failure.Connect) }
    private suspend fun poll(session: Session, rule: TrackingRule): Boolean = try {
        val committed = session.sync(rule)
        if (committed && rule.workspace == null) {
            try {
                val workspace = session.source.projectWorkspace(rule.project.id)
                dao.identifyWorkspace(rule.account, rule.project.id, workspace.id, workspace.name)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Retry legacy workspace discovery on the next successful poll. */ }
        }
        committed
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        dao.error(rule.account, rule.project.id, rule.revision, describe(e, Failure.Network))
        false
    }

    override suspend fun sync() {
        val s = session()
        coroutineScope { dao.projects(s.account).map { async { poll(s, it.rule()) } }.awaitAll() }
    }
    override suspend fun workspaces() = session().source.workspaces()
    override suspend fun projects(workspace: String) = session().source.projects(workspace)
    override suspend fun sections(project: String) = session().source.sections(project)
    override suspend fun save(rule: TrackingRule, sections: List<Ref>) {
        require(rule.account == session().account)
        dao.save(rule, sections)
    }
    override suspend fun disable(project: String) = dao.disable(session().account, project)
    override suspend fun select(name: String, workspace: WorkspaceKey) =
        dao.put(WorkspaceSelection(account.value, workspace.provider, workspace.id, name))
    override suspend fun saveView(view: SavedView, workspace: WorkspaceKey) = dao.saveView(account.value, view, workspace)
    override suspend fun selectWorkspace(workspace: WorkspaceKey) = dao.put(InboxLocation(account.value, workspace.provider, workspace.id))
    override suspend fun read(id: String) = dao.markRead(account.value, id)
    override suspend fun detail(id: String): String {
        val s = session()
        val (issue, notes) = s.source.detail(id)
        if (issue.assignee != s.account) throw AppFailure(Failure.Reassigned)
        return notes
    }
    override suspend fun summarize(id: String, prompt: String) {
        dao.retrySummary(session().account, id, prompt)
    }

    private suspend fun <T> withReviews(block: suspend DesktopReviews.() -> T): T {
        val active = session()
        val action = active.scope.async { active.reviews.block() }
        return try { action.await() } finally { action.cancel() }
    }

    override suspend fun attachReviewRepository(project: ReviewProjectKey) = withReviews { attach(project) }
    override suspend fun detachReviewRepository(project: ReviewProjectKey, repositoryId: String) =
        withReviews { detach(project, repositoryId) }
    override suspend fun saveReviewProject(settings: ProjectReviewSettings) = withReviews { save(settings) }
    override suspend fun prepareReview(issueId: String, project: ReviewProjectKey, repositoryId: String) =
        withReviews { prepare(issueId, project, repositoryId) }
    override suspend fun runReview(preview: ReviewPreview, instructions: String, roles: Map<ReviewAgent, String>) =
        withReviews { submit(preview, instructions, roles) }
    override suspend fun retryReview(requestId: String, agent: ReviewAgent, expectedAttempt: Int) =
        withReviews { retry(requestId, agent, expectedAttempt) }

    override fun close() {
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        current?.source?.close()
        db.close()
    }
}
