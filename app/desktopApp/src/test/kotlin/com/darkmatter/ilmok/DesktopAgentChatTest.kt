package com.darkmatter.ilmok

import com.darkmatter.ilmok.application.AgentChatExchange
import com.darkmatter.ilmok.application.AgentChatReply
import com.darkmatter.ilmok.application.AgentChatRunner
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.ReviewAgent
import com.darkmatter.ilmok.storage.IlmokDatabase
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

@OptIn(ExperimentalPathApi::class)
class DesktopAgentChatTest {
    private data class Call(
        val agent: ReviewAgent,
        val history: List<AgentChatExchange>,
        val question: String,
        val answer: CompletableDeferred<String> = CompletableDeferred(),
    )

    @Test
    fun projectsSessionsAndOriginalRetryContextSurviveRestart() = runBlocking {
        withTimeout(15_000) {
            val directory = Files.createTempDirectory("ilmok-chat-db-")
            val path = directory.resolve("ilmok.db")
            val calls = Channel<Call>(Channel.UNLIMITED)
            val runner = AgentChatRunner { agent, history, question ->
                val call = Call(agent, history, question)
                calls.send(call)
                call.answer.await()
            }
            var job = SupervisorJob()
            var db = IlmokDatabase.open(path)
            fun library() = DesktopAgentChat(db.agentChatRecords(), runner, CoroutineScope(job + Dispatchers.IO))
            val claude = ReviewAgent.CLAUDE
            val codex = ReviewAgent.CODEX
            try {
                var app = library()
                val folder = app.createFolder("Design")
                val otherFolder = app.createFolder("Research")
                val session = app.createSession(folder.id, "Draft")
                val other = app.createSession(otherFolder.id, "Independent")
                app.renameFolder(folder.id, "Product design")
                app.renameSession(session.id, "Release planning")

                app.send(session.id, listOf(claude, codex, claude), "First question")
                val firstCalls = List(2) { calls.receive() }.associateBy { it.agent }
                assertEquals(setOf(claude, codex), firstCalls.keys)
                assertTrue(firstCalls.values.all { it.history.isEmpty() && it.question == "First question" })
                firstCalls.getValue(claude).answer.complete("Claude first answer")
                val first = app.turns(session.id).first { it.singleOrNull()?.replies?.get(claude) is AgentChatReply.Answer }.single()
                assertEquals(AgentChatReply.Pending, first.replies[codex])
                val busy = assertFailsWith<AppFailure> { app.send(session.id, listOf(claude), "Duplicate question") }
                assertEquals(Failure.AgentChatBusy, busy.reason)

                app.send(other.id, listOf(claude), "Independent question")
                val independent = calls.receive()
                assertTrue(independent.history.isEmpty())
                independent.answer.complete("Independent answer")
                app.turns(other.id).first { it.singleOrNull()?.replies?.get(claude) is AgentChatReply.Answer }
                firstCalls.getValue(codex).answer.complete("Codex first answer")
                app.turns(session.id).first { it.singleOrNull()?.replies?.get(codex) is AgentChatReply.Answer }

                val firstHistory = listOf(AgentChatExchange("First question", "Claude first answer"))
                app.send(session.id, listOf(claude), "Second question")
                val failedCall = calls.receive()
                assertEquals(firstHistory, failedCall.history)
                failedCall.answer.completeExceptionally(AppFailure(Failure.CliAuth))
                val failedTurn = app.turns(session.id).first { it.lastOrNull()?.replies?.get(claude) is AgentChatReply.Error }.last()
                assertEquals(AgentChatReply.Error(Failure.CliAuth), failedTurn.replies[claude])

                app.send(session.id, listOf(claude), "Third question")
                val thirdCall = calls.receive()
                assertEquals(firstHistory, thirdCall.history)
                thirdCall.answer.complete("Claude third answer")
                app.turns(session.id).first { it.size == 3 && it.last().replies[claude] is AgentChatReply.Answer }

                app.send(session.id, listOf(claude), "Interrupted question")
                val interruptedCall = calls.receive()
                assertEquals(firstHistory + AgentChatExchange("Third question", "Claude third answer"), interruptedCall.history)
                job.cancelAndJoin()
                db.close()

                job = SupervisorJob()
                db = IlmokDatabase.open(path)
                app = library()
                assertEquals("Product design", app.folders().first().single { it.id == folder.id }.name)
                assertEquals("Release planning", app.sessions(folder.id).first().single().title)
                assertEquals(other, app.sessions(otherFolder.id).first().single())
                val restored = app.turns(session.id).first()
                assertEquals(listOf("First question", "Second question", "Third question", "Interrupted question"), restored.map { it.question })
                assertEquals(AgentChatReply.Answer("Codex first answer"), restored.first().replies[codex])
                assertEquals(AgentChatReply.Error(Failure.ReviewInterrupted), restored.last().replies[claude])

                List(2) { async { app.retry(failedTurn.id, claude) } }.awaitAll()
                val retried = calls.receive()
                assertEquals("Second question", retried.question)
                assertEquals(firstHistory, retried.history)
                assertTrue(calls.tryReceive().isFailure)
                retried.answer.complete("Recovered second answer")
                val afterRetry = app.turns(session.id).first { it[1].replies[claude] is AgentChatReply.Answer }
                assertEquals(AgentChatReply.Answer("Recovered second answer"), afterRetry[1].replies[claude])
                assertEquals(restored[2], afterRetry[2])

                app.retry(restored.last().id, claude)
                val retriedInterrupted = calls.receive()
                assertEquals(interruptedCall.history, retriedInterrupted.history)
                retriedInterrupted.answer.complete("Recovered interrupted answer")
                val completed = app.turns(session.id).first { it.last().replies[claude] is AgentChatReply.Answer }
                assertEquals(AgentChatReply.Answer("Recovered interrupted answer"), completed.last().replies[claude])
            } finally {
                job.cancelAndJoin()
                db.close()
                directory.deleteRecursively()
            }
        }
    }
}
