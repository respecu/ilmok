package com.darkmatter.ilmok

import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.darkmatter.ilmok.domain.*
import kotlinx.coroutines.CancellationException

@Composable
internal fun Settings(desk: Desk, actions: DeskActions, perform: (suspend () -> Unit) -> Unit, formatTime: (Long) -> String) {
    var token by remember { mutableStateOf("") }
    var reconnect by remember { mutableStateOf(false) }
    var workspace by remember { mutableStateOf<Ref?>(null) }
    var project by remember { mutableStateOf<Ref?>(null) }
    var browsing by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.tracking_settings), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        val user = desk.user
        if (user == null || reconnect) {
            OutlinedTextField(token, { token = it }, label = { Text(stringResource(Res.string.pat)) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { val value = token.trim(); token = ""; perform { actions.connect(value); reconnect = false } }, enabled = token.isNotBlank()) { Text(stringResource(Res.string.connect)) }
        } else {
            Text("Asana · ${user.name}")
            TextButton({ reconnect = true }) { Text(stringResource(Res.string.change_account)) }
        }
        if (user != null) {
            HorizontalDivider()
            Text(stringResource(Res.string.tracked_projects), style = MaterialTheme.typography.titleLarge)
            desk.projects.forEach { track ->
                val rule = track.rule
                Text(rule.project.name, fontWeight = FontWeight.Bold)
                val count = desk.inbox.count { !it.completed && rule.project.id in it.memberships }
                Text(listOf(if (rule.sections == null) stringResource(Res.string.all_sections) else stringResource(Res.string.section_count, rule.sections.orEmpty().size),
                    if (rule.popup) stringResource(Res.string.notify_now) else stringResource(Res.string.report_only), if (rule.ai) stringResource(Res.string.claude_on) else stringResource(Res.string.ai_off)).joinToString(" · "))
                Text(track.lastSuccess?.let { stringResource(Res.string.last_sync_count, formatTime(it), count) } ?: stringResource(Res.string.awaiting_baseline))
                track.error?.let { Text(stringResource(Res.string.connection_error, it), color = MaterialTheme.colorScheme.error) }
                Row {
                    TextButton({ project = rule.project; browsing = true }) { Text(stringResource(Res.string.edit_settings)) }
                    TextButton({ perform { actions.disable(rule.project.id) } }) { Text(stringResource(Res.string.stop_tracking)) }
                }
            }
            Button({ browsing = true; workspace = null; project = null }) { Text(stringResource(Res.string.add_project)) }
            if (browsing) {
                HorizontalDivider()
                val p = project
                val w = workspace
                when {
                    p != null -> key(p.id) {
                        Catalog(stringResource(Res.string.section), p.id, { actions.sections(p.id) }) { sections ->
                            RuleEditor(user.id, p, desk.projects.firstOrNull { it.rule.project.id == p.id }?.rule, sections) { rule ->
                                perform { actions.save(rule, sections); browsing = false }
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
                Row {
                    if (workspace != null || project != null) TextButton({ if (project != null) project = null else workspace = null }) { Text(stringResource(Res.string.back)) }
                    TextButton({ browsing = false }) { Text(stringResource(Res.string.close)) }
                }
            }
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
        error.isNotBlank() -> { Text(error); TextButton({ attempt++ }) { Text(stringResource(Res.string.retry_catalog)) } }
        items == null -> Text(stringResource(Res.string.loading_list, label))
        else -> content(items.orEmpty())
    }
}

@Composable
private fun Picker(label: String, values: List<Ref>, select: (Ref) -> Unit) {
    var query by remember(label) { mutableStateOf("") }
    OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.search_list, label)) }, singleLine = true)
    val choices = values.filter { it.name.contains(query, true) }
    if (choices.isEmpty()) Text(stringResource(Res.string.no_choices))
    choices.forEach { TextButton({ select(it) }) { Text(it.name) } }
}

@Composable
private fun Check(label: String, enabled: Boolean, toggle: (Boolean) -> Unit) {
    Row(Modifier.clickable { toggle(!enabled) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(enabled, toggle)
        Text(label)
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
    Text(project.name, style = MaterialTheme.typography.titleLarge)
    Check(stringResource(Res.string.future_sections), all) { all = it }
    if (!all) {
        OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.search_sections)) }, singleLine = true)
        catalog.filter { it.name.contains(query, true) }.forEach { section ->
            Check(section.name, section.id in selected) { selected = if (it) selected + section.id else selected - section.id }
        }
    }
    Row {
        FilterChip(popup, { popup = true }, { Text(stringResource(Res.string.notify_now)) })
        Spacer(Modifier.width(8.dp))
        FilterChip(!popup, { popup = false }, { Text(stringResource(Res.string.report_only)) })
    }
    Check(stringResource(Res.string.enable_summaries), ai) { ai = it }
    if (ai) OutlinedTextField(prompt, { prompt = it }, label = { Text(stringResource(Res.string.summary_prompt)) }, modifier = Modifier.fillMaxWidth())
    Button(onClick = { save(TrackingRule(account, project, if (all) null else selected, popup, ai, prompt)) },
        enabled = (all || selected.isNotEmpty()) && (!ai || prompt.isNotBlank())) { Text(stringResource(Res.string.save_tracking)) }
}

@Composable
internal fun ViewEditor(desk: Desk, original: SavedView, close: () -> Unit, save: (SavedView) -> Unit) {
    var name by remember { mutableStateOf(original.name) }
    var projects by remember { mutableStateOf(original.projects) }
    var completed by remember { mutableStateOf(original.completed) }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(Res.string.save_personal_view)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.view_name)) }, singleLine = true)
            Text(stringResource(Res.string.view_all_projects))
            desk.projects.forEach { track ->
                val id = track.rule.project.id
                Check(track.rule.project.name, id in projects) { projects = if (it) projects + (id to null) else projects - id }
                if (id in projects) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(false to stringResource(Res.string.open_tasks), true to stringResource(Res.string.done), null to stringResource(Res.string.all_tasks)).forEach { (value, label) ->
                    FilterChip(completed == value, { completed = value }, { Text(label) })
                }
            }
        }
    }, confirmButton = {
        Button({ save(SavedView(name.trim(), projects, completed)) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.save)) }
    }, dismissButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } })
}
