package com.darkmatter.ilmok.application

import com.darkmatter.ilmok.domain.ReviewAgent
import kotlinx.coroutines.flow.Flow

data class AgentChatFolder(val id: String, val name: String)

data class AgentChatSession(val id: String, val folderId: String, val title: String)

data class AgentChatTurn(val id: String, val question: String, val replies: Map<ReviewAgent, AgentChatReply>)

sealed interface AgentChatReply {
    data object Pending : AgentChatReply
    data class Answer(val text: String) : AgentChatReply
    data class Error(val reason: Failure) : AgentChatReply
}

interface AgentChatLibrary {
    fun folders(): Flow<List<AgentChatFolder>>
    fun sessions(folderId: String): Flow<List<AgentChatSession>>
    fun turns(sessionId: String): Flow<List<AgentChatTurn>>
    suspend fun createFolder(name: String): AgentChatFolder
    suspend fun renameFolder(folderId: String, name: String)
    suspend fun createSession(folderId: String, title: String): AgentChatSession
    suspend fun renameSession(sessionId: String, title: String)
    suspend fun send(sessionId: String, agents: List<ReviewAgent>, question: String)
    suspend fun retry(turnId: String, agent: ReviewAgent)
}
