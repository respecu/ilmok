package com.darkmatter.ilmok.application

import com.darkmatter.ilmok.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

interface IssueSource {
    suspend fun me(): Ref
    suspend fun workspaces(): List<Ref>
    suspend fun projects(workspace: String): List<Ref>
    suspend fun sections(project: String): List<Ref>
    suspend fun issues(project: String): List<Issue>
    suspend fun detail(issue: String): Pair<Issue, String>
}

interface TrackingStore {
    /** The store checks the revision and evaluates against durable history inside one transaction. */
    suspend fun commit(rule: TrackingRule, issues: List<Issue>): Boolean
}

class SyncProject(private val scope: CoroutineScope, private val source: IssueSource, private val store: TrackingStore) {
    private val lock = Mutex()
    private val running = mutableMapOf<TrackingRule, Deferred<Boolean>>()

    suspend operator fun invoke(rule: TrackingRule): Boolean {
        val job = lock.withLock {
            running[rule]?.takeUnless { it.isCompleted } ?: scope.async {
                store.commit(rule, source.issues(rule.project.id))
            }.also { running[rule] = it }
        }
        try {
            return job.await()
        } finally {
            withContext(NonCancellable) {
                lock.withLock { if (job.isCompleted && running[rule] === job) running.remove(rule) }
            }
        }
    }
}

fun interface AgentRunner {
    suspend fun summarize(prompt: String, title: String, body: String): String
}
