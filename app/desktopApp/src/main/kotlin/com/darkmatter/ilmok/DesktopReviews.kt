package com.darkmatter.ilmok

import com.darkmatter.ilmok.agents.DesktopGitRepository
import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.IlmokDatabase
import java.awt.KeyboardFocusManager
import java.util.UUID
import javax.swing.JFileChooser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.swing.Swing

/** An authenticated account owns this worker for the lifetime of its desktop session. */
internal class DesktopReviews(
    private val account: String,
    private val source: IssueSource,
    private val db: IlmokDatabase,
    private val runner: CodeReviewRunner,
    private val chooseDirectory: suspend () -> String? = ::chooseRepositoryDirectory,
) {
    private val records = db.records()
    private val git = DesktopGitRepository()
    private val provider = "asana"

    private suspend fun settings(key: ReviewProjectKey): ProjectReviewSettings {
        if (key.account != account || key.workspace.provider != provider) throw AppFailure(Failure.ReviewUnavailable)
        return records.reviewSettings(key) ?: throw AppFailure(Failure.ReviewUnavailable)
    }

    suspend fun attach(key: ReviewProjectKey) {
        settings(key)
        val path = chooseDirectory() ?: return
        val repo = git.inspect(path)
        records.linkReviewRepository(key, LocalRepository(UUID.randomUUID().toString(), repo.displayName, repo.rootPath))
    }

    suspend fun detach(key: ReviewProjectKey, repositoryId: String) {
        settings(key)
        records.unlinkReviewRepository(key, repositoryId)
    }

    suspend fun save(value: ProjectReviewSettings) {
        settings(value.project)
        records.saveReviewSettings(value)
    }

    private suspend fun permittedSettings(key: ReviewProjectKey, issue: Issue): ProjectReviewSettings {
        val config = settings(key)
        if (issue.assignee != account) throw AppFailure(Failure.Reassigned)
        if (!config.enabled) throw AppFailure(Failure.ReviewDisabled)
        val tracked = records.project(account, key.project)?.tracked()?.copy(review = config)
        if (eligibleReviewProjects(account, issue, listOfNotNull(tracked)).isEmpty()) {
            throw AppFailure(Failure.ReviewUnavailable)
        }
        return config
    }

    private fun ProjectReviewSettings.repository(id: String): LocalRepository =
        repositories.firstOrNull { it.id == id } ?: throw AppFailure(Failure.ReviewRepositoryUnavailable)

    suspend fun prepare(issueId: String, key: ReviewProjectKey, repositoryId: String): ReviewPreview {
        settings(key)
        val (issue, body) = source.detail(issueId)
        val repository = permittedSettings(key, issue).repository(repositoryId)
        val commit = git.inspect(repository.rootPath)
        val context = git.readContext(repository.rootPath, commit.commitSha)
        return ReviewPreview(
            requestId = UUID.randomUUID().toString(), issueId = issue.id, project = key, repository = repository,
            commitSha = commit.commitSha, input = ReviewIssueInput(issue.title, body),
            fileCount = context.fileCount, isPartial = context.isPartial,
        )
    }

    suspend fun submit(preview: ReviewPreview, instructions: String, roles: Map<ReviewAgent, String>) {
        if (preview.fileCount == 0) throw AppFailure(Failure.ReviewInvalidInput)
        settings(preview.project)
        val (issue, _) = source.detail(preview.issueId)
        val config = permittedSettings(preview.project, issue)
        val draft = ReviewDraft(preview.requestId, preview.project, preview.issueId, preview.repository.id,
            preview.commitSha, preview.input, instructions, roles)
        val review = buildReview(draft, config, System.currentTimeMillis())
        records.enqueueReview(review.request, review.attempts)
    }

    suspend fun retry(requestId: String, agent: ReviewAgent, expectedAttempt: Int) {
        val history = records.reviewRequest(account, provider, requestId) ?: throw AppFailure(Failure.ReviewUnavailable)
        val request = history.request
        val (issue, _) = source.detail(request.issueId)
        permittedSettings(request.project, issue).repository(request.repository.id)
        records.retryReview(account, provider, requestId, agent, expectedAttempt)
    }

    suspend fun processQueue() {
        records.recoverReviews(account, provider, System.currentTimeMillis())
        db.invalidationTracker.createFlow("ReviewRequestRow", "ReviewAttemptRow").collect {
            val pending = records.queuedReviews(account, provider)
            for ((request, group) in pending.groupBy { it.first }) {
                process(request, group.map { it.second })
            }
        }
    }

    private suspend fun process(request: ReviewRequest, attempts: List<ReviewAttempt>) = supervisorScope {
        // Resolve one pinned input per group. Each runner records its own completion or failure.
        val code = async(start = CoroutineStart.LAZY) {
            val (issue, _) = source.detail(request.issueId)
            val repo = permittedSettings(request.project, issue).repository(request.repository.id)
            git.readContext(repo.rootPath, request.commitSha)
        }
        attempts.map { attempt ->
            launch {
                if (!records.claimReview(account, provider, request.id, attempt.agent, attempt.attempt,
                        System.currentTimeMillis())) return@launch
                try {
                    val context = code.await()
                    if (context.fileCount == 0) throw AppFailure(Failure.GitReadFailed)
                    val config = settings(request.project)
                    if (!config.enabled) throw AppFailure(Failure.ReviewDisabled)
                    config.repository(request.repository.id)
                    val answer = runner.review(request, attempt, context.promptData)
                    records.finishReview(account, provider, request.id, attempt.agent, attempt.attempt,
                        System.currentTimeMillis(), result = answer)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    records.finishReview(account, provider, request.id, attempt.agent, attempt.attempt,
                        System.currentTimeMillis(), failure = (failure as? AppFailure)?.reason ?: Failure.Operation)
                }
            }
        }.joinAll()
        code.cancel()
    }
}

private suspend fun chooseRepositoryDirectory(): String? = withContext(Dispatchers.Swing) {
    val chooser = JFileChooser().apply {
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    val window = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
    if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.absolutePath else null
}
