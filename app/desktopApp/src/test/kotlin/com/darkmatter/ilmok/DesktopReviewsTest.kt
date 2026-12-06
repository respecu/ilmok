package com.darkmatter.ilmok

import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.storage.IlmokDatabase
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.*
import kotlinx.coroutines.*

class DesktopReviewsTest {
    private val user = Ref("fixture", "QA")
    private val project = Ref("payments", "Payments")
    private val workspace = Workspace(WorkspaceKey.asana("studio"), "Studio")
    private val key = ReviewProjectKey(user.id, workspace.key, project.id)

    private inner class FixtureSource : IssueSource {
        var issue = Issue("qa", "Receipt button", user.id, false, mapOf(project.id to null))
        var body = "Check the receipt button."
        override suspend fun detail(issue: String) = this.issue to body
        override suspend fun me() = user
        override suspend fun workspaces() = listOf(Ref(workspace.key.id, workspace.name))
        override suspend fun projects(workspace: String) = listOf(project)
        override suspend fun sections(project: String) = emptyList<Ref>()
        override suspend fun issues(project: String) = listOf(issue)
    }

    private fun git(root: Path, vararg args: String) {
        val cmd = listOf("git", "-c", "user.name=Fixture", "-c", "user.email=qa@example.invalid",
            "-c", "commit.gpgSign=false", "-c", "core.hooksPath=" + root.resolve("unused-hooks")) + args
        val process = ProcessBuilder(cmd).directory(root.toFile()).redirectErrorStream(true).start()
        val out = process.inputStream.bufferedReader().readText()
        assertEquals(0, process.waitFor(), out)
    }

    @Test fun restartMarksClaimedWorkInterruptedAndKeepsOtherAgentsQueued() = runBlocking {
        val dir = Files.createTempDirectory("ilmok-interrupted-review")
        val file = dir.resolve("fixture.db")
        var db = IlmokDatabase.open(file)
        try {
            val store = db.records()
            store.save(TrackingRule(user.id, project, workspace = workspace), emptyList())
            val repository = LocalRepository("repo", "fixture", "/fixture")
            val settings = store.linkReviewRepository(key, repository).copy(enabled = true)
            store.saveReviewSettings(settings)
            val review = buildReview(ReviewDraft("request", key, "issue", repository.id, "c".repeat(40),
                ReviewIssueInput("QA", "Fixture"), "Review", ReviewAgent.entries.associateWith { it.name }), settings, 1L)
            store.enqueueReview(review.request, review.attempts)
            assertTrue(store.claimReview(user.id, "asana", "request", ReviewAgent.CLAUDE, 1, 2L))
            assertFalse(store.claimReview(user.id, "asana", "request", ReviewAgent.CLAUDE, 1, 2L))
            db.close()
            db = IlmokDatabase.open(file)
            val reopened = db.records()
            reopened.recoverReviews(user.id, "asana", 3L)
            assertNull(reopened.reviewRequest("other", "asana", "request"))
            assertNull(reopened.reviewRequest(user.id, "jira", "request"))
            assertEquals(2, reopened.queuedReviews(user.id, "asana").size)
            val attempts = reopened.reviewRequest(user.id, "asana", "request")!!.latestAttempts
            assertEquals(ReviewState.INTERRUPTED, attempts.single { it.agent == ReviewAgent.CLAUDE }.state)
            assertTrue(reopened.retryReview(user.id, "asana", "request", ReviewAgent.CLAUDE, 1))
            assertFalse(reopened.retryReview(user.id, "asana", "request", ReviewAgent.CLAUDE, 1))
            assertEquals(3, reopened.queuedReviews(user.id, "asana").size)
        } finally {
            db.close()
            dir.toFile().deleteRecursively()
        }
    }

    @Test fun trioKeepsConfirmedInputAndRetriesOnlyFailedAgentAfterRestart() = runBlocking {
        val temp = Files.createTempDirectory("ilmok-review-fixture")
        val repository = Files.createDirectory(temp.resolve("fixture-code"))
        val dbPath = temp.resolve("fixture.db")
        var db = IlmokDatabase.open(dbPath)
        var worker: Job? = null
        try {
            val source = FixtureSource()
            git(repository, "init")
            val file = repository.resolve("Receipt.kt")
            Files.writeString(file, "class OriginalReceipt")
            Files.writeString(repository.resolve(".env"), "FIXTURE_ONLY=excluded-value")
            git(repository, "add", "-f", "Receipt.kt", ".env")
            git(repository, "commit", "-m", "Initial fixture")
            Files.writeString(file, "class UncommittedReceipt")
            Files.writeString(repository.resolve("untracked.kt"), "class UntrackedReceipt")
            val records = db.records()
            val rule = TrackingRule(user.id, project, workspace = workspace)
            records.signIn(user)
            records.save(rule, emptyList())
            records.commit(records.project(user.id, project.id)!!.rule(), listOf(source.issue))
            val calls = ConcurrentLinkedQueue<Pair<ReviewAgent, String>>()
            val runner = CodeReviewRunner { request, attempt, code ->
                calls.add(attempt.agent to code)
                assertEquals("Receipt button", request.input.title)
                assertEquals("Check the receipt button.", request.input.body)
                assertTrue("OriginalReceipt" in code)
                assertFalse(listOf("ChangedReceipt", "UncommittedReceipt", "UntrackedReceipt", "excluded-value").any { it in code })
                if (attempt.agent == ReviewAgent.CODEX && attempt.attempt == 1) throw AppFailure(Failure.CliAuth)
                "QA result from " + attempt.agent.name
            }
            fun openReviews() = DesktopReviews(user.id, source, db, runner) { repository.toString() }
            var reviews = openReviews()
            reviews.attach(key)
            val config = records.reviewSettings(key)!!
            val repo = config.repositories.single()
            reviews.save(config.copy(enabled = true, defaultRepositoryId = repo.id))
            val preview = reviews.prepare(source.issue.id, key, repo.id)
            assertEquals(1, preview.fileCount)
            assertTrue(preview.isPartial)
            Files.writeString(file, "class ChangedReceipt")
            git(repository, "commit", "-am", "Move fixture HEAD")
            source.issue = source.issue.copy(title = "Later title")
            source.body = "Later body"
            val roles = ReviewAgent.entries.associateWith { it.name }
            reviews.submit(preview, "Review the receipt flow", roles)
            reviews.submit(preview, "Review the receipt flow", roles)
            worker = launch { reviews.processQueue() }

            suspend fun awaitHistory(count: Int): ReviewHistory = withTimeout(15_000) {
                var history: ReviewHistory
                do {
                    delay(20)
                    history = db.records().reviewHistory(user.id, "asana", source.issue.id).single()
                } while (history.attempts.size != count || history.latestAttempts.any {
                    it.state == ReviewState.QUEUED || it.state == ReviewState.RUNNING
                })
                history
            }

            val first = awaitHistory(3)
            assertEquals(1, first.attempts.count { it.failure == Failure.CliAuth })
            assertTrue(records.reports(user.id).isEmpty())
            worker.cancelAndJoin()
            db.close()
            db = IlmokDatabase.open(dbPath)
            reviews = openReviews()
            worker = launch { reviews.processQueue() }
            source.issue = source.issue.copy(assignee = "another-user")
            assertEquals(Failure.Reassigned, assertFailsWith<AppFailure> {
                reviews.retry(first.request.id, ReviewAgent.CODEX, 1)
            }.reason)
            source.issue = source.issue.copy(assignee = user.id)
            reviews.retry(first.request.id, ReviewAgent.CODEX, 1)
            val final = awaitHistory(4)
            assertEquals(preview.commitSha, final.request.commitSha)
            assertTrue(final.latestAttempts.all { it.state == ReviewState.SUCCEEDED })
            assertEquals(mapOf(ReviewAgent.CLAUDE to 1, ReviewAgent.CODEX to 2, ReviewAgent.ANTIGRAVITY to 1),
                calls.groupingBy { it.first }.eachCount())
            assertEquals(1, calls.map { it.second }.distinct().size)
            val desk = db.records().desk(user.id)
            assertEquals(1, desk.inbox.size)
            assertEquals(1, desk.reviewHistory.getValue(source.issue.id).size)
            assertTrue(desk.reports.isEmpty())
        } finally {
            worker?.cancelAndJoin()
            db.close()
            temp.toFile().deleteRecursively()
        }
    }
}
