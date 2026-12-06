package com.darkmatter.ilmok

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Settings(
    desk: Desk, actions: DeskActions, perform: (suspend () -> Unit) -> Unit,
    formatTime: (Long) -> String,
) {
    var browsing by remember { mutableStateOf(false) }
    var workspace by remember { mutableStateOf<Ref?>(null) }
    var project by remember { mutableStateOf<Ref?>(null) }
    var reviewProject by remember { mutableStateOf<String?>(null) }
    val reviewTrack = desk.projects.find { it.rule.project.id == reviewProject }
    val scroll = rememberScrollState()
    LaunchedEffect(browsing, project?.id, workspace?.id, reviewProject) { scroll.scrollTo(0) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(Space.regular)) {
        PageHeader(stringResource(Res.string.tracking_settings), null, art = true)
        val user = desk.user
        if (reviewTrack != null) {
            SettingsPanel(Symbol.Link, reviewTrack.rule.project.name) {
                ReviewProjectEditor(reviewTrack, actions) { reviewProject = null }
            }
        } else if (browsing && user != null) {
            SettingsPanel(Symbol.Projects, project?.name ?: workspace?.name ?: stringResource(Res.string.add_project)) {
                val p = project
                val w = workspace
                when {
                    p != null -> key(p.id) {
                        Catalog(stringResource(Res.string.section), p.id, { actions.sections(p.id) }) { sections ->
                            RuleEditor(user.id, p, desk.projects.find { it.rule.project.id == p.id }?.rule, sections) { rule ->
                                val owner = w?.let { Workspace(WorkspaceKey.asana(it.id), it.name) }
                                    ?: desk.projects.find { it.rule.project.id == p.id }?.rule?.workspace
                                perform { actions.save(rule.copy(workspace = owner), sections); browsing = false }
                            }
                        }
                    }
                    w != null -> Catalog(stringResource(Res.string.project), w.id, { actions.projects(w.id) }) { values ->
                        Picker(stringResource(Res.string.workspace_projects, w.name), values) { project = it }
                    }
                    else -> Catalog(stringResource(Res.string.workspace), user.id, { actions.workspaces() }) { values ->
                        Picker(stringResource(Res.string.workspace), values) { workspace = it }
                    }
                }
                HorizontalDivider()
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (w != null || p != null) Action(stringResource(Res.string.back), Symbol.Back, {
                        if (p != null) project = null else workspace = null
                    })
                    TextButton({ browsing = false }) { Text(stringResource(Res.string.close)) }
                }
            }
        } else {
            AccountPanel(user, actions, perform)
            actions.agentConnections?.let { AgentConnectionsPanel(it, perform) }
            if (user != null) SettingsPanel(Symbol.Projects, stringResource(Res.string.tracked_projects)) {
                desk.projects.forEach { track ->
                    val rule = track.rule
                    Text(rule.project.name, style = MaterialTheme.typography.titleSmall)
                    rule.workspace?.let { Caption(it.name) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                        Tag(if (rule.sections == null) stringResource(Res.string.all_sections)
                            else stringResource(Res.string.section_count, rule.sections.orEmpty().size))
                        Tag(stringResource(if (rule.popup) Res.string.notify_now else Res.string.report_only))
                        Tag(stringResource(if (rule.ai) Res.string.claude_on else Res.string.ai_off), if (rule.ai) Tone.Accent else Tone.Neutral)
                    }
                    val count = desk.inbox.count { !it.completed && rule.project.id in it.memberships }
                    Caption(track.lastSuccess?.let { stringResource(Res.string.last_sync_count, formatTime(it), count) }
                        ?: stringResource(Res.string.awaiting_baseline))
                    track.error?.let { Notice(stringResource(Res.string.connection_error, it)) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Action(stringResource(Res.string.edit_settings), Symbol.Settings, {
                            workspace = null; project = rule.project; browsing = true
                        })
                        TextButton({ perform { actions.disable(rule.project.id) } }) { Text(stringResource(Res.string.stop_tracking)) }
                        Action(stringResource(Res.string.review_settings), Symbol.Link, { reviewProject = rule.project.id })
                    }
                    HorizontalDivider()
                }
                Action(stringResource(Res.string.add_project), Symbol.Plus, {
                    workspace = null; project = null; browsing = true
                }, primary = true)
            }
        }
    }
}

@Composable
internal fun SettingsPanel(icon: Symbol, title: String, content: @Composable ColumnScope.() -> Unit) {
    Panel(Modifier.widthIn(max = Layout.settingsMax).fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(Space.large), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
                IconTile(icon)
                SectionTitle(title)
            }
            content()
        }
    }
}

@Composable
private fun AccountPanel(user: Ref?, actions: DeskActions, perform: (suspend () -> Unit) -> Unit) {
    var token by remember { mutableStateOf("") }
    var reconnect by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    SettingsPanel(Symbol.Link, stringResource(Res.string.account_connection)) {
        if (user == null || reconnect) {
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.pat)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation())
            Action(stringResource(Res.string.connect), Symbol.Link, {
                val value = token.trim()
                token = ""
                connecting = true
                perform { try { actions.connect(value); reconnect = false } finally { connecting = false } }
            }, primary = true, enabled = token.isNotBlank() && !connecting)
        } else {
            Text(user.name, style = MaterialTheme.typography.titleSmall)
            Action(stringResource(Res.string.change_account), Symbol.Link, { reconnect = true })
        }
    }
}

@Composable
private fun Catalog(label: String, id: String, fetch: suspend () -> List<Ref>, content: @Composable (List<Ref>) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var items by remember(label, id) { mutableStateOf<List<Ref>?>(null) }
    var error by remember(label, id) { mutableStateOf("") }
    LaunchedEffect(label, id, attempt) {
        error = ""
        try { items = fetch() } catch (e: CancellationException) { throw e } catch (e: Exception) { error = describe(e) }
    }
    when {
        error.isNotBlank() -> { Notice(error); Action(stringResource(Res.string.retry_catalog), Symbol.Sync, { attempt++ }) }
        items == null -> Caption(stringResource(Res.string.loading_list, label))
        else -> content(items.orEmpty())
    }
}

@Composable
private fun Picker(label: String, values: List<Ref>, select: (Ref) -> Unit) {
    var query by remember(label) { mutableStateOf("") }
    SearchBox(query, { query = it }, stringResource(Res.string.search_list, label), Modifier.fillMaxWidth())
    val choices = values.filter { it.name.contains(query, true) }
    if (choices.isEmpty()) Caption(stringResource(Res.string.no_choices))
    choices.forEach { choice -> NavItem(choice.name, Symbol.Projects, false, { select(choice) }) }
}

@Composable
internal fun Check(label: String, checked: Boolean, enabled: Boolean = true, toggle: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = toggle)
        .heightIn(min = Layout.control).padding(horizontal = Space.tiny),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
        Checkbox(checked, onCheckedChange = null, enabled = enabled)
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun RuleEditor(account: String, project: Ref, previous: TrackingRule?, catalog: List<Ref>, save: (TrackingRule) -> Unit) {
    var all by remember { mutableStateOf(previous?.sections == null) }
    var selected by remember { mutableStateOf(previous?.sections.orEmpty()) }
    var popup by remember { mutableStateOf(previous?.popup ?: true) }
    var ai by remember { mutableStateOf(previous?.ai ?: false) }
    val initialPrompt = stringResource(Res.string.default_prompt)
    var prompt by remember { mutableStateOf(previous?.prompt ?: initialPrompt) }
    var query by remember { mutableStateOf("") }
    Check(stringResource(Res.string.future_sections), all) { all = it }
    if (!all) {
        SearchBox(query, { query = it }, stringResource(Res.string.search_sections), Modifier.fillMaxWidth())
        catalog.filter { it.name.contains(query, true) }.forEach { section ->
            Check(section.name, section.id in selected) { selected = if (it) selected + section.id else selected - section.id }
        }
    }
    HorizontalDivider()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        FilterChip(popup, { popup = true }, { Text(stringResource(Res.string.notify_now)) })
        FilterChip(!popup, { popup = false }, { Text(stringResource(Res.string.report_only)) })
    }
    Check(stringResource(Res.string.enable_summaries), ai) { ai = it }
    if (ai) OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.summary_prompt)) })
    Action(stringResource(Res.string.save_tracking), Symbol.Check, {
        save(TrackingRule(account, project, if (all) null else selected, popup, ai, prompt))
    }, primary = true, enabled = (all || selected.isNotEmpty()) && (!ai || prompt.isNotBlank()))
}

@Composable
internal fun ViewEditor(projectList: List<Tracked>, inbox: List<Issue>, original: SavedView, named: Boolean,
    close: () -> Unit, save: (SavedView) -> Unit) {
    var name by remember { mutableStateOf(original.name) }
    var projects by remember { mutableStateOf(original.projects) }
    var completed by remember { mutableStateOf(original.completed) }
    var due by remember { mutableStateOf(original.due) }
    var legacy by remember { mutableStateOf(original.providerFilters) }
    var selections by remember { mutableStateOf(original.fieldSelections) }
    val dateNeeded = due.mode in listOf(DueMode.On, DueMode.Before, DueMode.After)
    AlertDialog(onDismissRequest = close, icon = { Glyph(if (named) Symbol.Bookmark else Symbol.Settings) },
        title = { Text(stringResource(if (named) Res.string.save_personal_view else Res.string.inbox_filters)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (named) OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.view_name)) }, singleLine = true)
            Caption(stringResource(Res.string.view_all_projects))
            projectList.forEach { track ->
                val id = track.rule.project.id
                Check(track.rule.project.name, id in projects) { projects = if (it) projects + (id to null) else projects - id }
                if (id in projects) {
                    Column(Modifier.padding(start = Space.large)) {
                        Check(stringResource(Res.string.all_sections), projects[id] == null) { projects = projects + (id to if (it) null else emptySet()) }
                        projects[id]?.let { sections ->
                            track.catalog.forEach { section ->
                                Check(section.name, section.id in sections) {
                                    projects = projects + (id to if (it) sections + section.id else sections - section.id)
                                }
                            }
                        }
                    }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                listOf(false to Res.string.open_tasks, true to Res.string.done, null to Res.string.all_tasks).forEach { (value, label) ->
                    FilterChip(completed == value, { completed = value }, { Text(stringResource(label)) })
                }
            }
            Caption(stringResource(Res.string.deadline))
            val modes = listOf(DueMode.Any to Res.string.all_tasks, DueMode.On to Res.string.date_on,
                DueMode.Before to Res.string.date_before, DueMode.After to Res.string.date_after, DueMode.Missing to Res.string.no_deadline)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                modes.forEach { (mode, label) ->
                    FilterChip(due.mode == mode, { due = due.copy(mode = mode) }, { Text(stringResource(label)) })
                }
            }
            if (dateNeeded) OutlinedTextField(due.date, { due = due.copy(date = it.trim()) }, singleLine = true,
                label = { Text(stringResource(Res.string.iso_date)) }, isError = due.date.isNotBlank() && !validFilterDate(due.date))
            HorizontalDivider()
            LocalFieldFilters(inbox, selections) { selections = it }
            if (legacy.isNotEmpty()) {
                Caption(stringResource(Res.string.retired_filters))
                TextButton({ legacy = emptyMap() }) { Text(stringResource(Res.string.remove_retired_filters)) }
            }
            TextButton({ projects = emptyMap(); completed = false; due = DueFilter(); selections = emptyMap(); legacy = emptyMap() }) {
                Text(stringResource(Res.string.reset_filters))
            }
        }
    }, confirmButton = {
        Action(stringResource(if (named) Res.string.save else Res.string.apply_filters), Symbol.Check, {
            save(SavedView(name.trim(), projects, completed, if (dateNeeded) due else DueFilter(due.mode), legacy, selections))
        }, primary = true, enabled = (!named || name.isNotBlank()) && (!dateNeeded || validFilterDate(due.date)))
    }, dismissButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } })
}
