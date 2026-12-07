package com.darkmatter.ilmok

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.application.AgentChatLibrary
import com.darkmatter.ilmok.application.AgentChatReply
import com.darkmatter.ilmok.application.AgentChatSession
import com.darkmatter.ilmok.application.AgentChatTurn
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.ReviewAgent
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import org.jetbrains.compose.resources.stringResource

internal data class ChatData<T>(val value: T? = null, val error: String? = null)

@Composable
internal fun <T> observeChat(flow: Flow<T>, reload: Int): ChatData<T> = key(flow) {
    val data by produceState(ChatData<T>(), flow, reload) {
        value = ChatData()
        try {
            flow.collect { value = ChatData(value = it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = ChatData(error = describe(e))
        }
    }
    data
}

@Composable
internal fun AgentChat(
    session: AgentChatSession,
    connections: AgentConnections,
    library: AgentChatLibrary,
    perform: (suspend () -> Unit) -> Unit,
    openSettings: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf<Set<ReviewAgent>?>(null) }
    var sending by remember { mutableStateOf(false) }
    var transcriptReload by remember { mutableIntStateOf(0) }
    val transcriptData = observeChat(remember(library, session.id) { library.turns(session.id) }, transcriptReload)
    val turns = transcriptData.value.orEmpty()
    val busy = turns.any { AgentChatReply.Pending in it.replies.values }
    var providers by remember(connections) { mutableStateOf<List<ReviewAgent>?>(null) }
    var loadError by remember(connections) { mutableStateOf<String?>(null) }
    var reload by remember(connections) { mutableIntStateOf(0) }
    val transcript = rememberLazyListState()
    LaunchedEffect(connections, reload) {
        loadError = null
        try {
            providers = connections.configured().map { it.agent }.distinct()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = describe(e)
        }
    }
    LaunchedEffect(turns.size) {
        if (turns.isNotEmpty()) transcript.scrollToItem(turns.lastIndex)
    }

    val available = providers.orEmpty()
    val previousSelection = turns.lastOrNull()?.replies?.keys.orEmpty().intersect(available.toSet())
    val selected = selection ?: previousSelection.ifEmpty { available.take(1).toSet() }
    val recipients = available.filter { it in selected }
    val error = loadError
    when {
        error != null -> {
            Notice(error)
            Action(stringResource(Res.string.retry_catalog), Symbol.Sync, { reload++ })
        }
        providers == null -> Caption(stringResource(Res.string.agent_loading))
        available.isEmpty() -> {
            Caption(stringResource(Res.string.agent_chat_no_agents))
            Action(stringResource(Res.string.agent_connections), Symbol.Settings, openSettings)
        }
        else -> FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            for (agent in available) {
                val checked = agent in selected
                FilterChip(checked, { selection = if (checked) selected - agent else selected + agent },
                    label = { Text(agent.label()) })
            }
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.regular)) {
        val transcriptError = transcriptData.error
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                transcriptError != null -> Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    Notice(transcriptError)
                    Action(stringResource(Res.string.retry_catalog), Symbol.Sync, { transcriptReload++ })
                }
                transcriptData.value == null -> Caption(stringResource(Res.string.agent_chat_loading))
                else -> LazyColumn(Modifier.fillMaxSize(), state = transcript,
                    verticalArrangement = Arrangement.spacedBy(Space.regular)) {
                    items(turns, key = { it.id }) { turn ->
                        ChatTurn(turn) { agent -> perform { library.retry(turn.id, agent) } }
                    }
                }
            }
        }
        if (available.isNotEmpty()) {
            Caption(stringResource(Res.string.agent_chat_scope))
            OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), maxLines = 4,
                label = { Text(stringResource(Res.string.agent_chat_question)) })
            Action(stringResource(Res.string.agent_chat_send), Symbol.Spark, {
                val question = draft
                selection = selected
                sending = true
                perform {
                    try {
                        library.send(session.id, recipients, question)
                        if (draft == question) draft = ""
                    } finally {
                        sending = false
                    }
                }
            }, primary = true, enabled = transcriptData.value != null && draft.isNotBlank() &&
                recipients.isNotEmpty() && !busy && !sending)
        }
    }
}

@Composable
private fun ChatTurn(turn: AgentChatTurn, retry: (ReviewAgent) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Tag(stringResource(Res.string.agent_chat_you), Tone.Accent)
                SelectionContainer { Text(turn.question) }
            }
        }
        for ((agent, reply) in turn.replies) {
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SectionTitle(agent.label())
                    when (reply) {
                        is AgentChatReply.Answer -> SelectionContainer { Text(reply.text) }
                        is AgentChatReply.Error -> {
                            Notice(agentChatFailureMessage(reply.reason))
                            Action(stringResource(Res.string.agent_chat_retry), Symbol.Sync, { retry(agent) })
                        }
                        AgentChatReply.Pending -> Caption(stringResource(Res.string.agent_chat_pending))
                    }
                }
            }
        }
    }
}
