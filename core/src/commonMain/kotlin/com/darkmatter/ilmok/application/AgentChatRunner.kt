package com.darkmatter.ilmok.application

import com.darkmatter.ilmok.domain.ReviewAgent

data class AgentChatExchange(val question: String, val answer: String)

fun interface AgentChatRunner {
    suspend fun reply(agent: ReviewAgent, history: List<AgentChatExchange>, question: String): String
}
