package com.darkmatter.ilmok.domain

import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import kotlin.test.*

class CodeReviewTest {
    private val workspace = Workspace(WorkspaceKey.asana("workspace"), "Workspace")
    private val one = LocalRepository("one", "Frontend", "/frontend")
    private val two = LocalRepository("two", "Backend", "/backend")
    private val issue = Issue("issue", "Example QA", "me", false, mapOf("web" to null, "api" to null, "disabled" to null))
    private val web = tracked("web", defaultRepositoryId = one.id)
    private val api = tracked("api", defaultRepositoryId = two.id)

    private fun tracked(project: String, account: String = "me", defaultRepositoryId: String = one.id, enabled: Boolean = true): Tracked {
        val rule = TrackingRule(account, Ref(project, project), workspace = workspace)
        val settings = ProjectReviewSettings(requireNotNull(rule.reviewProjectKey()), enabled, listOf(one, two),
            defaultRepositoryId, ReviewAgent.CLAUDE, "Project instructions")
        return Tracked(rule, emptyList(), 0, null, settings)
    }

    private fun draft(settings: ProjectReviewSettings, roles: Map<ReviewAgent, String>) = ReviewDraft(
        "request", settings.project, issue.id, two.id, "a".repeat(40), ReviewIssueInput(issue.title, "Synthetic issue"),
        "One-time instructions", roles,
    )

    @Test fun optionsUseAssignedIssueMembershipsAndExactProjectScope() {
        val apiWithOldSettings = api.copy(rule = api.rule.copy(workspace = Workspace(WorkspaceKey("jira", workspace.key.id), "Jira")))
        val projects = listOf(web, api, tracked("disabled", enabled = false), tracked("web", account = "other"), apiWithOldSettings)
        assertEquals(listOf(web, api), eligibleReviewProjects("me", issue, projects))
        assertTrue(eligibleReviewProjects("me", issue.copy(assignee = "other"), projects).isEmpty())
        val viewOfIssue = issue.copy(memberships = mapOf("web" to null))
        val desk = Desk(user = Ref("me", "Fixture"), projects = projects,
            reviewMemberships = mapOf(issue.id to issue.memberships.keys))
        assertEquals(listOf(web, api), desk.reviewOptions(viewOfIssue))
    }

    @Test fun oneTimeSelectionKeepsProjectDefaultsAndRejectsInvalidDrafts() {
        val settings = assertNotNull(web.review)
        val single = draft(settings, mapOf(ReviewAgent.CODEX to ""))
        val history = buildReview(single, settings, 1)
        assertEquals(two, history.request.repository)
        assertEquals(single.input, history.request.input)
        assertEquals(single.instructions, history.request.instructions)
        assertEquals(ReviewAttempt("request", ReviewAgent.CODEX, "", 1), history.attempts.single())
        assertEquals(one, settings.defaultRepository)
        assertEquals(two, api.review?.defaultRepository)
        assertEquals(ReviewAgent.CLAUDE, settings.defaultAgent)
        assertEquals(Failure.ReviewUnavailable, assertFailsWith<AppFailure> { buildReview(single, assertNotNull(api.review), 2) }.reason)
        assertEquals(Failure.ReviewDisabled, assertFailsWith<AppFailure> { buildReview(single, settings.copy(enabled = false), 2) }.reason)
        assertEquals(Failure.ReviewRepositoryUnavailable, assertFailsWith<AppFailure> {
            buildReview(single, settings.copy(repositories = listOf(one)), 2)
        }.reason)
        assertEquals(Failure.ReviewInvalidInput, assertFailsWith<AppFailure> { buildReview(single.copy(commitSha = "main"), settings, 2) }.reason)
    }

    @Test fun attemptsKeepIndependentOutcomesAndRetryWithOriginalRole() {
        val settings = assertNotNull(web.review)
        val roles = ReviewAgent.entries.associateWith { "Review ${it.name}" }
        val planned = buildReview(draft(settings, roles), settings, 1)
        assertEquals(roles, planned.attempts.associate { it.agent to it.role })
        val claude = planned.attempts.first().copy(state = ReviewState.SUCCEEDED, result = "Requirements covered")
        val codex = planned.attempts[1].copy(state = ReviewState.FAILED, failure = Failure.CliTimeout, finishedAt = 2)
        val antigravity = planned.attempts.last().copy(state = ReviewState.INTERRUPTED, failure = Failure.ReviewInterrupted)
        val retry = assertNotNull(retryReviewAttempt(codex))
        assertEquals(ReviewAttempt(planned.request.id, codex.agent, codex.role, 2), retry)
        assertNull(retryReviewAttempt(claude))
        assertNull(retryReviewAttempt(retry))
        assertNotNull(retryReviewAttempt(antigravity))
        val history = planned.copy(attempts = listOf(claude, codex, antigravity, retry))
        assertEquals(listOf(claude, retry, antigravity), history.latestAttempts)
        assertFailsWith<AppFailure> { buildReview(draft(settings, roles - ReviewAgent.CLAUDE), settings, 2) }
        assertFailsWith<AppFailure> { buildReview(draft(settings, roles + (ReviewAgent.CODEX to " ")), settings, 2) }
    }
}
