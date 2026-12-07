package com.darkmatter.ilmok

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.application.AgentChatFolder
import com.darkmatter.ilmok.application.AgentChatLibrary
import com.darkmatter.ilmok.application.AgentChatSession
import com.darkmatter.ilmok.design.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal class AgentChatNavigation {
    var folderId by mutableStateOf<String?>(null)
    var sessionId by mutableStateOf<String?>(null)
}

private data class ChatNameEditor(
    val title: StringResource,
    val field: StringResource,
    val initial: String = "",
    val save: suspend (String) -> Unit,
)

@Composable
internal fun AgentChatWorkspace(
    navigation: AgentChatNavigation,
    library: AgentChatLibrary,
    connections: AgentConnections,
    perform: (suspend () -> Unit) -> Unit,
    openSettings: () -> Unit,
) {
    var editor by remember { mutableStateOf<ChatNameEditor?>(null) }
    var folderReload by remember { mutableIntStateOf(0) }
    var sessionReload by remember { mutableIntStateOf(0) }
    val folders = observeChat(remember(library) { library.folders() }, folderReload)
    val folder = folders.value?.firstOrNull { it.id == navigation.folderId } ?: folders.value?.firstOrNull()
    val sessions = if (folder == null) ChatData(value = emptyList<AgentChatSession>()) else
        observeChat(remember(library, folder.id) { library.sessions(folder.id) }, sessionReload)
    val session = sessions.value?.firstOrNull { it.id == navigation.sessionId }

    PageHeader(stringResource(Res.string.agent_chat), null, art = false)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= Layout.sidebarBreakpoint
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.regular)) {
            if (split || session == null) {
                ChatFolders(
                    if (split) Modifier.width(Layout.sidebar) else Modifier.fillMaxWidth(),
                    folders, folder, sessions, session,
                    selectFolder = {
                        navigation.folderId = it.id
                        navigation.sessionId = null
                    },
                    selectSession = { navigation.sessionId = it.id },
                    createFolder = {
                        editor = ChatNameEditor(Res.string.agent_chat_new_folder, Res.string.agent_chat_folder_name) { name ->
                            navigation.folderId = library.createFolder(name).id
                            navigation.sessionId = null
                        }
                    },
                    renameFolder = { selected ->
                        editor = ChatNameEditor(Res.string.agent_chat_rename_folder, Res.string.agent_chat_folder_name, selected.name) { name ->
                            library.renameFolder(selected.id, name)
                        }
                    },
                    createSession = { selected ->
                        editor = ChatNameEditor(Res.string.agent_chat_new, Res.string.agent_chat_session_name) { title ->
                            navigation.folderId = selected.id
                            navigation.sessionId = library.createSession(selected.id, title).id
                        }
                    },
                    reloadFolders = { folderReload++ },
                    reloadSessions = { sessionReload++ },
                )
            }
            if (session != null) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (!split) IconAction(stringResource(Res.string.agent_chat_back), Symbol.Back) { navigation.sessionId = null }
                        Column(Modifier.weight(1f)) {
                            folder?.let { Caption(it.name) }
                            SectionTitle(session.title)
                        }
                        IconAction(stringResource(Res.string.agent_chat_rename_session), Symbol.Settings) {
                            editor = ChatNameEditor(Res.string.agent_chat_rename_session, Res.string.agent_chat_session_name, session.title) { title ->
                                library.renameSession(session.id, title)
                            }
                        }
                    }
                    key(session.id) { AgentChat(session, connections, library, perform, openSettings) }
                }
            } else if (split && folder != null && sessions.value?.isNotEmpty() == true) {
                Caption(stringResource(Res.string.agent_chat_select_session), Modifier.padding(Space.regular))
            }
        }
    }
    editor?.let { ChatNameDialog(it) { editor = null } }
}

@Composable
private fun ChatFolders(
    modifier: Modifier,
    folders: ChatData<List<AgentChatFolder>>,
    folder: AgentChatFolder?,
    sessions: ChatData<List<AgentChatSession>>,
    session: AgentChatSession?,
    selectFolder: (AgentChatFolder) -> Unit,
    selectSession: (AgentChatSession) -> Unit,
    createFolder: () -> Unit,
    renameFolder: (AgentChatFolder) -> Unit,
    createSession: (AgentChatFolder) -> Unit,
    reloadFolders: () -> Unit,
    reloadSessions: () -> Unit,
) {
    Panel(modifier.fillMaxHeight()) {
        LazyColumn(Modifier.fillMaxSize().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            item {
                SectionTitle(stringResource(Res.string.agent_chat_folders))
                Action(stringResource(Res.string.agent_chat_new_folder), Symbol.Plus, createFolder)
            }
            val folderError = folders.error
            when {
                folderError != null -> item {
                    Notice(folderError)
                    Action(stringResource(Res.string.retry_catalog), Symbol.Sync, reloadFolders)
                }
                folders.value == null -> item { Caption(stringResource(Res.string.agent_chat_loading)) }
                folders.value.isEmpty() -> item { Caption(stringResource(Res.string.agent_chat_empty_folders)) }
                else -> items(folders.value, key = { "folder-${it.id}" }) { row ->
                    NavItem(row.name, Symbol.Projects, row.id == folder?.id, { selectFolder(row) })
                }
            }
            if (folder != null) {
                item {
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        SectionTitle(stringResource(Res.string.agent_chat_sessions), Modifier.weight(1f))
                        IconAction(stringResource(Res.string.agent_chat_rename_folder), Symbol.Settings) { renameFolder(folder) }
                    }
                    Action(stringResource(Res.string.agent_chat_new), Symbol.Plus, { createSession(folder) }, primary = true)
                }
                val sessionError = sessions.error
                when {
                    sessionError != null -> item {
                        Notice(sessionError)
                        Action(stringResource(Res.string.retry_catalog), Symbol.Sync, reloadSessions)
                    }
                    sessions.value == null -> item { Caption(stringResource(Res.string.agent_chat_loading)) }
                    sessions.value.isEmpty() -> item { Caption(stringResource(Res.string.agent_chat_empty_sessions)) }
                    else -> items(sessions.value, key = { "session-${it.id}" }) { row ->
                        NavItem(row.title, Symbol.Note, row.id == session?.id, { selectSession(row) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatNameDialog(editor: ChatNameEditor, close: () -> Unit) {
    var name by remember(editor) { mutableStateOf(editor.initial) }
    var saving by remember(editor) { mutableStateOf(false) }
    var error by remember(editor) { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = { if (!saving) close() },
        title = { Text(stringResource(editor.title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = !saving,
                    label = { Text(stringResource(editor.field)) })
                error?.let { Notice(it) }
            }
        },
        confirmButton = {
            TextButton({
                saving = true
                error = null
                scope.launch {
                    try {
                        editor.save(name.trim())
                        close()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = describe(e)
                    } finally {
                        saving = false
                    }
                }
            }, enabled = name.isNotBlank() && !saving) { Text(stringResource(Res.string.save)) }
        },
        dismissButton = { TextButton(close, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
    )
}
