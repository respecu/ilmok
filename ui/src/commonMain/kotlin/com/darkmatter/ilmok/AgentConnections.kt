package com.darkmatter.ilmok

import com.darkmatter.ilmok.domain.ReviewAgent

data class AgentConnection(val agent: ReviewAgent, val executablePath: String? = null)

enum class AgentConnectionStatus {
    Missing, Unresponsive, SignedIn, SignInRequired, SignInUnverified,
}

interface AgentConnections {
    suspend fun configured(): List<AgentConnection>
    suspend fun save(connection: AgentConnection): AgentConnection
    suspend fun check(agent: ReviewAgent): AgentConnectionStatus
}
