package com.darkmatter.ilmok

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private enum class Page(val title: StringResource, val symbol: Symbol) {
    Inbox(Res.string.inbox, Symbol.Inbox), Reports(Res.string.reports, Symbol.Reports),
    Chat(Res.string.agent_chat, Symbol.Spark), Settings(Res.string.settings, Symbol.Settings)
}

@Composable
fun App() {
    val result = stringResource(Res.string.review_sample_result)
    IlmokApp(remember(result) { sampleDesk(result) }, formatTime = { kotlin.time.Instant.fromEpochMilliseconds(it).toString() })
}

@Composable
fun IlmokApp(
    desk: Desk, actions: DeskActions? = null, status: String = "",
    formatTime: (Long) -> String = { it.toString() }, openReport: String? = null,
    navigationReset: Int = 0, onReportOpened: () -> Unit = {},
) {
    IlmokTheme {
        val chatLibrary = actions?.agentChat
        val connections = actions?.agentConnections
        val chatAvailable = chatLibrary != null && connections != null
        val chatNavigation = remember(chatLibrary) { AgentChatNavigation() }
        BoxWithConstraints(Modifier.fillMaxSize().safeContentPadding()) {
            val sidebar = maxWidth >= Layout.sidebarBreakpoint
            val split = maxWidth >= Layout.splitBreakpoint
            key(desk.user?.id, navigationReset) {
                var page by remember { mutableStateOf(Page.Inbox) }
                var picked by remember { mutableStateOf(if (actions == null && split) desk.inbox.firstOrNull()?.id else null) }
                var query by remember { mutableStateOf("") }
                var sampleView by remember { mutableStateOf("") }
                var sampleWorkspace by remember { mutableStateOf(WorkspaceKey.allAsana) }
                val workspace = if (actions == null) sampleWorkspace else desk.workspace
                val sampleDefaults = remember { mutableStateMapOf<WorkspaceKey, SavedView>() }
                var editing by remember { mutableStateOf(false) }
                var filtering by remember { mutableStateOf(false) }
                var message by remember { mutableStateOf("") }
                var syncing by remember { mutableStateOf(false) }
                val scope = rememberCoroutineScope()
                val perform: (suspend () -> Unit) -> Unit = { block ->
                    scope.launch {
                        try { message = ""; block() } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { message = describe(e) }
                    }
                }
                fun navigate(next: Page) { page = next; picked = null; query = ""; message = "" }
                fun selectView(name: String) {
                    navigate(Page.Inbox)
                    if (actions == null) sampleView = name else perform { actions.select(name, workspace) }
                }
                LaunchedEffect(openReport) {
                    if (openReport != null) {
                        navigate(Page.Reports)
                        picked = openReport
                        actions?.read(openReport)
                        onReportOpened()
                    }
                }
                val selected = if (actions == null) sampleView else desk.selected
                val sample = actions == null
                val navigation = if (sample && workspace != WorkspaceKey.allAsana) desk.copy(views = emptyList()) else desk
                val view = navigation.views.find { it.name == selected }
                    ?: (if (sample) sampleDefaults[workspace] else null) ?: desk.defaultView
                val projects = desk.workspaceProjects(workspace)
                val workspaceInbox = remember(desk.inbox, desk.projects, workspace) { desk.workspaceInbox(workspace) }
                val inbox = workspaceInbox.filter { view.matches(it) && it.title.contains(query, true) }
                val reportById = remember(desk.reports) { desk.reports.associateBy { it.issue.id } }
                val rows = if (page == Page.Inbox) inbox else desk.reports.map { it.issue }.filter { it.title.contains(query, true) }
                val issue = rows.find { it.id == picked }
                val unread = desk.reports.count { !it.read }
                val title = when (page) {
                    Page.Inbox -> view.name.ifBlank { stringResource(Res.string.my_inbox) }
                    Page.Reports -> stringResource(Res.string.reports)
                    Page.Chat -> stringResource(Res.string.agent_chat)
                    Page.Settings -> stringResource(Res.string.tracking_settings)
                }
                val go: (Page) -> Unit = { if (it == Page.Inbox) selectView("") else navigate(it) }
                val edit: (() -> Unit)? = if (actions != null && desk.user != null) ({ editing = true }) else null
                Row(Modifier.fillMaxSize()) {
                    if (sidebar) {
                        Sidebar(navigation, page, selected, actions != null, chatAvailable, unread, go, ::selectView, edit)
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    Column(Modifier.weight(1f).fillMaxHeight()) {
                        if (!sidebar) CompactNavigation(navigation, page, selected, actions != null, chatAvailable, unread, go, ::selectView, edit)
                        Column(Modifier.fillMaxSize().padding(if (sidebar) Space.large else Space.medium),
                            verticalArrangement = Arrangement.spacedBy(Space.regular)) {
                            val banner = message.ifBlank { status }
                            if (banner.isNotEmpty()) Notice(banner)
                            if (page == Page.Settings && actions != null) {
                                Settings(desk, actions, perform, formatTime)
                            } else if (page == Page.Chat && connections != null && chatLibrary != null) {
                                AgentChatWorkspace(chatNavigation, chatLibrary, connections, perform) { navigate(Page.Settings) }
                            } else {
                                if (split || issue == null) {
                                    val subtitle = when {
                                        page == Page.Reports -> stringResource(Res.string.unread_total, unread)
                                        projects.isNotEmpty() -> stringResource(Res.string.project_total, projects.size)
                                        else -> null
                                    }
                                    PageHeader(title, subtitle, art = sidebar)
                                }
                                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.regular)) {
                                    if (split || issue == null) {
                                        TaskList(Modifier.weight(1f), if (page == Page.Inbox) desk.copy(projects = projects) else desk,
                                            rows, if (page == Page.Reports) reportById else null,
                                            picked, query, { query = it }, formatTime, syncing,
                                            sync = if (actions != null && desk.user != null) ({
                                                if (!syncing) {
                                                    syncing = true
                                                    perform { try { actions.sync() } finally { syncing = false } }
                                                }
                                            }) else null, openSettings = if (actions != null) ({ navigate(Page.Settings) }) else null,

                                            filters = if (page == Page.Inbox && desk.user != null) ({
                                                InboxFilterBar(desk.workspaces, workspace, view != SavedView(view.name), { next ->
                                                    navigate(Page.Inbox)
                                                    if (actions == null) { sampleWorkspace = next; sampleView = "" }
                                                    else perform { actions.selectWorkspace(next) }
                                                }, { filtering = true })
                                                if (view.providerFilters.isNotEmpty()) Notice(stringResource(Res.string.retired_filters))
                                            }) else null,
                                            select = { id ->
                                                picked = id
                                                if (page == Page.Reports) perform { actions?.read(id) }
                                            })
                                    }
                                    if (issue != null) {
                                        val detailWidth = if (split) Modifier.width(Layout.detail) else Modifier.fillMaxWidth()
                                        IssueDetail(detailWidth, issue, reportById[issue.id], desk, actions, perform, formatTime,
                                            split, onClose = { picked = null })
                                    }
                                }
                            }
                        }
                    }
                }
                if (editing || filtering) key(workspace) {
                    ViewEditor(projects, workspaceInbox, view, editing, { editing = false; filtering = false }) { edited ->
                        val newView = if (editing) edited else edited.copy(name = "")
                        perform {
                            if (actions != null) actions.saveView(newView, workspace)
                            else { sampleDefaults[workspace] = newView; sampleView = "" }
                            editing = false; filtering = false; navigate(Page.Inbox)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Brand() {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
        BrandMark()
        Text(stringResource(Res.string.app_name), style = MaterialTheme.typography.headlineSmall)
    }
}

@Composable
private fun Sidebar(
    desk: Desk, page: Page, selected: String, connectedApp: Boolean, chatAvailable: Boolean, unread: Int,
    go: (Page) -> Unit, selectView: (String) -> Unit, edit: (() -> Unit)?,
) {
    Column(Modifier.width(Layout.sidebar).fillMaxHeight().background(MaterialTheme.colorScheme.surface).padding(Space.medium)) {
        Box(Modifier.padding(horizontal = Space.small, vertical = Space.regular)) { Brand() }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Caption(stringResource(Res.string.workspace), Modifier.padding(start = Space.medium, top = Space.large, bottom = Space.small))
            NavItem(stringResource(Res.string.inbox), Symbol.Inbox, page == Page.Inbox && selected.isEmpty(), { go(Page.Inbox) })
            if (connectedApp) NavItem(stringResource(Res.string.reports), Symbol.Reports, page == Page.Reports, { go(Page.Reports) }, unread)
            if (chatAvailable) NavItem(stringResource(Res.string.agent_chat), Symbol.Spark, page == Page.Chat, { go(Page.Chat) })
            if (desk.views.isNotEmpty() || edit != null) {
                Row(Modifier.fillMaxWidth().padding(start = Space.medium, top = Space.large), verticalAlignment = Alignment.CenterVertically) {
                    Caption(stringResource(Res.string.saved_views), Modifier.weight(1f))
                    if (edit != null) IconAction(stringResource(Res.string.edit_view), Symbol.Plus, edit)
                }
                desk.views.forEach { view ->
                    NavItem(view.name, Symbol.Bookmark, page == Page.Inbox && selected == view.name, { selectView(view.name) })
                }
            }
        }
        if (connectedApp) NavItem(stringResource(Res.string.settings), Symbol.Settings, page == Page.Settings, { go(Page.Settings) })
        HorizontalDivider(Modifier.padding(vertical = Space.small), color = MaterialTheme.colorScheme.outlineVariant)
        desk.user?.let { Identity(it.name) } ?: Caption(stringResource(Res.string.no_account), Modifier.padding(Space.medium))
    }
}

@Composable
private fun CompactNavigation(
    desk: Desk, page: Page, selected: String, connectedApp: Boolean, chatAvailable: Boolean, unread: Int,
    go: (Page) -> Unit, selectView: (String) -> Unit, edit: (() -> Unit)?,
) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = Space.medium, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically) {
        Brand()
        Spacer(Modifier.weight(1f))
        Box {
            IconAction(stringResource(Res.string.open_navigation), Symbol.Menu) { open = true }
            DropdownMenu(open, { open = false }) {
                val pages = if (connectedApp) Page.entries.filter { it != Page.Chat || chatAvailable } else listOf(Page.Inbox)
                pages.forEach { dest ->
                    DropdownMenuItem(text = { Text(stringResource(dest.title)) }, leadingIcon = { Glyph(dest.symbol) },
                        trailingIcon = { if (dest == Page.Reports && unread > 0) Tag(unread.toString(), Tone.Accent) },
                        onClick = { open = false; go(dest) })
                }
                if (desk.views.isNotEmpty() || edit != null) HorizontalDivider()
                desk.views.forEach { view ->
                    DropdownMenuItem(text = { Text(view.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Glyph(Symbol.Bookmark) }, trailingIcon = { if (page == Page.Inbox && selected == view.name) Glyph(Symbol.Check) },
                        onClick = { open = false; selectView(view.name) })
                }
                if (edit != null) DropdownMenuItem(text = { Text(stringResource(Res.string.edit_view)) }, leadingIcon = { Glyph(Symbol.Plus) },
                    onClick = { open = false; edit() })
            }
        }
    }
}
