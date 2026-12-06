package com.darkmatter.ilmok.domain

import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure

enum class ReviewAgent { CLAUDE, CODEX, ANTIGRAVITY }

data class ReviewProjectKey(val account: String, val workspace: WorkspaceKey, val project: String)

data class LocalRepository(val id: String, val name: String, val rootPath: String)

data class ProjectReviewSettings(
    val project: ReviewProjectKey,
    val enabled: Boolean = false,
    val repositories: List<LocalRepository> = emptyList(),
    val defaultRepositoryId: String? = null,
    val defaultAgent: ReviewAgent = ReviewAgent.CLAUDE,
    val instructions: String = "",
) {
    val defaultRepository: LocalRepository?
        get() = repositories.find { it.id == defaultRepositoryId } ?: repositories.firstOrNull()
}

data class ReviewIssueInput(val title: String, val body: String)

data class ReviewPreview(
    val requestId: String,
    val issueId: String,
    val project: ReviewProjectKey,
    val repository: LocalRepository,
    val commitSha: String,
    val input: ReviewIssueInput,
    val fileCount: Int = 0,
    val isPartial: Boolean = false,
)

data class ReviewDraft(
    val requestId: String,
    val project: ReviewProjectKey,
    val issueId: String,
    val repositoryId: String,
    val commitSha: String,
    val input: ReviewIssueInput,
    val instructions: String,
    val roles: Map<ReviewAgent, String>,
)

data class ReviewRequest(
    val id: String,
    val project: ReviewProjectKey,
    val issueId: String,
    val repository: LocalRepository,
    val commitSha: String,
    val input: ReviewIssueInput,
    val instructions: String,
    val createdAt: Long,
)

enum class ReviewState { QUEUED, RUNNING, SUCCEEDED, FAILED, INTERRUPTED }

data class ReviewAttempt(
    val requestId: String,
    val agent: ReviewAgent,
    val role: String,
    val attempt: Int,
    val state: ReviewState = ReviewState.QUEUED,
    val result: String? = null,
    val failure: Failure? = null,
    val startedAt: Long? = null,
    val finishedAt: Long? = null,
)

data class ReviewHistory(val request: ReviewRequest, val attempts: List<ReviewAttempt>) {
    val latestAttempts: List<ReviewAttempt>
        get() = ReviewAgent.entries.mapNotNull { agent ->
            attempts.filter { it.agent == agent }.maxByOrNull { it.attempt }
        }
}

fun TrackingRule.reviewProjectKey(): ReviewProjectKey? = workspace?.let {
    ReviewProjectKey(account, it.key, project.id)
}

fun eligibleReviewProjects(account: String, issue: Issue, projects: List<Tracked>): List<Tracked> {
    if (issue.assignee != account) return emptyList()
    return projects.filter { tracked ->
        val rule = tracked.rule
        val settings = tracked.review
        rule.account == account && rule.project.id in issue.memberships && settings != null &&
            settings.project == rule.reviewProjectKey() && settings.enabled && settings.repositories.isNotEmpty()
    }
}

private val fullCommitSha = Regex("[a-fA-F0-9]{40}|[a-fA-F0-9]{64}")

fun buildReview(draft: ReviewDraft, settings: ProjectReviewSettings, createdAt: Long): ReviewHistory {
    if (draft.project != settings.project) throw AppFailure(Failure.ReviewUnavailable)
    if (!settings.enabled) throw AppFailure(Failure.ReviewDisabled)
    val repository = settings.repositories.find { it.id == draft.repositoryId }
        ?: throw AppFailure(Failure.ReviewRepositoryUnavailable)
    val singleAgent = draft.roles.size == 1
    val allAgents = draft.roles.keys == ReviewAgent.entries.toSet() && draft.roles.values.all { it.isNotBlank() }
    if (draft.requestId.isBlank() || draft.issueId.isBlank() || !fullCommitSha.matches(draft.commitSha) ||
        !(singleAgent || allAgents)) throw AppFailure(Failure.ReviewInvalidInput)
    val request = ReviewRequest(draft.requestId, draft.project, draft.issueId, repository, draft.commitSha,
        draft.input, draft.instructions, createdAt)
    val attempts = ReviewAgent.entries.mapNotNull { agent ->
        draft.roles[agent]?.let { role -> ReviewAttempt(request.id, agent, role, attempt = 1) }
    }
    return ReviewHistory(request, attempts)
}

fun retryReviewAttempt(attempt: ReviewAttempt): ReviewAttempt? = when (attempt.state) {
    ReviewState.FAILED, ReviewState.INTERRUPTED -> ReviewAttempt(attempt.requestId, attempt.agent, attempt.role, attempt.attempt + 1)
    else -> null
}
