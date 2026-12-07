package com.darkmatter.ilmok

import com.darkmatter.ilmok.application.AgentChatFolder
import com.darkmatter.ilmok.application.AgentChatLibrary
import com.darkmatter.ilmok.application.AgentChatReply
import com.darkmatter.ilmok.application.AgentChatRunner
import com.darkmatter.ilmok.application.AgentChatSession
import com.darkmatter.ilmok.application.AgentChatTurn
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.ReviewAgent
import com.darkmatter.ilmok.storage.AgentChatFolderRow
import com.darkmatter.ilmok.storage.AgentChatRecords
import com.darkmatter.ilmok.storage.AgentChatSessionRow
import com.darkmatter.ilmok.storage.AgentChatTurnRow
import com.darkmatter.ilmok.storage.AgentChatWork
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal class DesktopAgentChat(
    private val records: AgentChatRecords,
    private val runner: AgentChatRunner,
    private val scope: CoroutineScope,
) : AgentChatLibrary {
    private val recovered = scope.async { records.recover(Failure.ReviewInterrupted.name) }

    override fun folders() = records.folders().map { rows -> rows.map(AgentChatFolderRow::folder) }

    override fun sessions(folderId: String) = records.sessions(folderId).map { rows -> rows.map(AgentChatSessionRow::session) }

    override fun turns(sessionId: String) = flow {
        recovered.await()
        emitAll(records.turns(sessionId).map { rows ->
            rows.groupBy { it.turnId }.map { (id, replies) ->
                AgentChatTurn(id, replies.first().question, replies.associate { ReviewAgent.valueOf(it.agent) to it.reply() })
            }
        })
    }

    override suspend fun createFolder(name: String): AgentChatFolder {
        val folder = AgentChatFolderRow(id(), requiredText(name))
        records.insert(folder)
        return folder.folder()
    }

    override suspend fun renameFolder(folderId: String, name: String) {
        if (records.renameFolder(folderId, requiredText(name)) == 0) throw AppFailure(Failure.Operation)
    }

    override suspend fun createSession(folderId: String, title: String): AgentChatSession {
        val session = AgentChatSessionRow(id(), folderId, requiredText(title))
        records.insert(session)
        return session.session()
    }

    override suspend fun renameSession(sessionId: String, title: String) {
        if (records.renameSession(sessionId, requiredText(title)) == 0) throw AppFailure(Failure.Operation)
    }

    override suspend fun send(sessionId: String, agents: List<ReviewAgent>, question: String) {
        if (agents.isEmpty()) throw AppFailure(Failure.Operation)
        val turn = AgentChatTurnRow(id = id(), sessionId = sessionId, question = requiredText(question))
        val selected = agents.distinct()
        // The app scope owns submission once accepted, regardless of which screen the caller opens next.
        scope.async {
            recovered.await()
            records.enqueue(turn, selected).forEach(::start)
        }.await()
    }

    override suspend fun retry(turnId: String, agent: ReviewAgent) {
        scope.async {
            recovered.await()
            records.retry(turnId, agent)?.let(::start)
        }.await()
    }

    private fun start(work: AgentChatWork) {
        scope.launch {
            val answer = try {
                runner.reply(work.agent, records.history(work), work.turn.question)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val reason = (e as? AppFailure)?.reason ?: Failure.Operation
                records.finish(work.turn.id, work.agent.name, null, reason.name)
                return@launch
            }
            records.finish(work.turn.id, work.agent.name, answer, null)
        }
    }

    private fun id(): String = UUID.randomUUID().toString()

    private fun requiredText(value: String): String =
        value.trim().takeIf(String::isNotEmpty) ?: throw AppFailure(Failure.Operation)
}
