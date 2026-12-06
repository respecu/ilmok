package com.darkmatter.ilmok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.ReviewAgent
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AgentConnectionsPanel(connections: AgentConnections, perform: (suspend () -> Unit) -> Unit) {
    var entries by remember(connections) { mutableStateOf<List<AgentConnection>?>(null) }
    var loadError by remember(connections) { mutableStateOf<String?>(null) }
    var reload by remember(connections) { mutableIntStateOf(0) }
    var editing by remember(connections) { mutableStateOf<AgentConnection?>(null) }
    var saving by remember(connections) { mutableStateOf(false) }
    LaunchedEffect(connections, reload) {
        loadError = null
        try {
            entries = connections.configured()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = describe(e)
        }
    }

    SettingsPanel(Symbol.Spark, stringResource(Res.string.agent_connections)) {
        val available = entries
        val error = loadError
        when {
            error != null -> {
                Notice(error)
                Action(stringResource(Res.string.retry_catalog), Symbol.Sync, { reload++ })
            }
            available == null -> Caption(stringResource(Res.string.agent_loading))
            else -> {
                Caption(stringResource(Res.string.agent_connections_used_by_features))
                val unregistered = ReviewAgent.entries.filter { agent -> available.none { it.agent == agent } }
                val draft = editing
                if (draft != null) {
                    val existing = available.any { it.agent == draft.agent }
                    ReviewChoice(
                        stringResource(Res.string.agent_provider), draft.agent,
                        if (existing) listOf(draft.agent) else unregistered,
                        { it.label() }, { editing = draft.copy(agent = it) }, enabled = !saving,
                    )
                    OutlinedTextField(
                        draft.executablePath.orEmpty(), { editing = draft.copy(executablePath = it) },
                        Modifier.fillMaxWidth(), enabled = !saving,
                        label = { Text(stringResource(Res.string.agent_executable_path)) },
                        supportingText = { Text(stringResource(Res.string.agent_automatic_path_hint)) },
                        singleLine = true,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Action(stringResource(Res.string.save), Symbol.Check, {
                            saving = true
                            perform {
                                try {
                                    val stored = connections.save(draft)
                                    entries = (available.filterNot { it.agent == stored.agent } + stored).sortedBy { it.agent.ordinal }
                                    editing = null
                                } finally {
                                    saving = false
                                }
                            }
                        }, primary = true, enabled = !saving)
                        TextButton({ editing = null }, enabled = !saving) { Text(stringResource(Res.string.close)) }
                    }
                } else if (unregistered.isNotEmpty()) {
                    Action(stringResource(Res.string.agent_add), Symbol.Plus,
                        { editing = AgentConnection(unregistered.first()) }, primary = available.isEmpty())
                }
                for (connection in available) {
                    key(connection.agent) {
                        AgentConnectionRow(connections, connection, enabled = draft == null) { editing = connection }
                    }
                }
            }
        }
    }
}

@Composable
private fun AgentConnectionRow(
    connections: AgentConnections,
    connection: AgentConnection,
    enabled: Boolean,
    edit: () -> Unit,
) {
    var attempt by remember(connections, connection) { mutableIntStateOf(0) }
    var status by remember(connections, connection, attempt) { mutableStateOf<AgentConnectionStatus?>(null) }
    var checkError by remember(connections, connection, attempt) { mutableStateOf<String?>(null) }
    LaunchedEffect(connections, connection, attempt) {
        try {
            status = connections.check(connection.agent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            checkError = describe(e)
        }
    }

    HorizontalDivider()
    Text(connection.agent.label(), style = MaterialTheme.typography.titleSmall)
    Caption(connection.executablePath ?: stringResource(Res.string.agent_automatic_path))
    val result = status
    val error = checkError
    when {
        error != null -> Notice(error)
        result != null -> Tag(
            stringResource(result.label()),
            if (result == AgentConnectionStatus.SignedIn) Tone.Success else Tone.Neutral,
        )
        else -> Caption(stringResource(Res.string.agent_checking))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Action(stringResource(Res.string.agent_check), Symbol.Sync, { attempt++ },
            enabled = enabled && (result != null || error != null))
        Action(stringResource(Res.string.agent_edit), Symbol.Settings, edit, enabled = enabled)
    }
}

private fun AgentConnectionStatus.label() = when (this) {
    AgentConnectionStatus.Missing -> Res.string.agent_check_missing
    AgentConnectionStatus.Unresponsive -> Res.string.agent_check_unresponsive
    AgentConnectionStatus.SignedIn -> Res.string.agent_check_signed_in
    AgentConnectionStatus.SignInRequired -> Res.string.agent_check_sign_in_required
    AgentConnectionStatus.SignInUnverified -> Res.string.agent_check_sign_in_unverified
}
