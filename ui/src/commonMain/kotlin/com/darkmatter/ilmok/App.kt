package com.darkmatter.ilmok

import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.darkmatter.ilmok.domain.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class Page(val label: org.jetbrains.compose.resources.StringResource) {
    Inbox(Res.string.inbox), Reports(Res.string.reports), Settings(Res.string.settings)
}

private val ink = Color(0xFF213734)
private val teal = Color(0xFF176859)
private val pale = Color(0xFFE3F0EB)
private val paper = Color(0xFFF7F8F5)
private val colors = lightColorScheme(primary = teal, onPrimary = Color.White, primaryContainer = pale,
    background = paper, surface = Color.White, onSurface = ink, onBackground = ink)

@Composable
fun App() {
    val desk = remember { sampleDesk() }
    IlmokApp(desk)
}

@Composable
fun IlmokApp(desk: Desk, actions: DeskActions? = null, status: String = "", formatTime: (Long) -> String = { it.toString() },
    openReport: String? = null, onReportOpened: () -> Unit = {}) {
    MaterialTheme(colorScheme = colors) {
        key(desk.user?.id) {
            var page by remember { mutableStateOf(Page.Inbox) }
            var picked by remember { mutableStateOf<String?>(null) }
            var query by remember { mutableStateOf("") }
            var sampleView by remember { mutableStateOf("") }
            var editView by remember { mutableStateOf(false) }
            var message by remember { mutableStateOf("") }
            val scope = rememberCoroutineScope()
            val perform: (suspend () -> Unit) -> Unit = { block ->
                scope.launch {
                    try { message = ""; block() } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { message = describe(e) }
                }
            }
            fun navigate(value: Page) { page = value; picked = null; query = ""; message = "" }
            LaunchedEffect(openReport) {
                if (openReport != null) {
                    navigate(Page.Reports)
                    picked = openReport
                    actions?.read(openReport)
                    onReportOpened()
                }
            }
            val selected = if (actions == null) sampleView else desk.selected
            val view = desk.views.find { it.name == selected } ?: SavedView("")
            val shown = desk.inbox.filter { view.matches(it) && it.title.contains(query, true) }
            val reports = desk.reports.filter { it.issue.title.contains(query, true) }
            val report = desk.reports.firstOrNull { it.issue.id == picked }
            val issue = if (page == Page.Inbox) shown.find { it.id == picked } else report?.issue
            BoxWithConstraints(Modifier.fillMaxSize().background(paper)) {
                val wide = maxWidth >= 840.dp
                Column(Modifier.fillMaxSize().safeContentPadding()) {
                    Row(Modifier.fillMaxWidth().background(ink).padding(horizontal = 18.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.app_name), color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
                        Spacer(Modifier.weight(1f))
                        (if (actions == null) listOf(Page.Inbox) else Page.entries).forEach { tab ->
                            TextButton(onClick = { navigate(tab) }) {
                                Text(stringResource(tab.label), color = if (page == tab) Color.White else Color(0xFFAFC5BE),
                                    fontWeight = if (page == tab) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    if (message.isNotEmpty() || status.isNotEmpty()) {
                        Text(message.ifEmpty { status }, Modifier.fillMaxWidth().background(Color(0xFFFFEECF)).padding(10.dp))
                    }
                    if (page == Page.Settings && actions != null) {
                        Settings(desk, actions, perform, formatTime)
                    } else {
                        val views: @Composable () -> Unit = {
                            ViewList(desk.views, selected, onSelect = { name ->
                                picked = null
                                if (actions == null) sampleView = name else perform { actions.select(name) }
                            }, edit = if (actions != null) ({ editView = true }) else null)
                        }
                        Row(Modifier.fillMaxSize()) {
                            if (wide && page == Page.Inbox) Column(Modifier.width(172.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp)) { views() }
                            if (wide || issue == null) Column(Modifier.weight(1f).fillMaxHeight().padding(if (wide) 20.dp else 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(if (page == Page.Inbox) selected.ifBlank { stringResource(Res.string.my_inbox) } else stringResource(Res.string.reports),
                                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                                    if (actions != null) TextButton(onClick = { perform { actions.sync() } }) { Text(stringResource(Res.string.sync_now)) }
                                }
                                if (!wide && page == Page.Inbox) Row(Modifier.horizontalScroll(rememberScrollState())) { views() }
                                OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.search_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                val rows = if (page == Page.Inbox) shown else reports.map { it.issue }
                                Text(stringResource(Res.string.item_count, rows.size), color = teal, style = MaterialTheme.typography.labelLarge)
                                if (rows.isEmpty()) {
                                    val empty = when {
                                        page == Page.Reports -> stringResource(Res.string.empty_reports)
                                        desk.user == null -> stringResource(Res.string.connect_first)
                                        desk.projects.isEmpty() -> stringResource(Res.string.track_first)
                                        desk.projects.any { it.lastSuccess == null && it.error == null } -> stringResource(Res.string.initial_sync)
                                        else -> stringResource(Res.string.no_matches)
                                    }
                                    Text(empty)
                                    if (actions != null && desk.projects.isEmpty()) Button({ navigate(Page.Settings) }) { Text(stringResource(Res.string.open_settings)) }
                                }
                                LazyColumn(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    items(rows, key = { it.id }) { row ->
                                        val history = if (page == Page.Reports) reports.find { it.issue.id == row.id } else null
                                        Surface(shape = RoundedCornerShape(8.dp), color = if (row.id == picked) pale else Color.White) {
                                            Column(Modifier.fillMaxWidth().clickable {
                                                picked = row.id
                                                if (history != null) perform { actions?.read(row.id) }
                                            }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                Text(history?.sources?.joinToString() ?: location(row, desk), style = MaterialTheme.typography.labelMedium, color = teal)
                                                Text(row.title, fontWeight = FontWeight.Medium)
                                                val meta = listOfNotNull(if (row.completed) stringResource(Res.string.done) else null, row.due?.let { stringResource(Res.string.due, it) },
                                                    history?.let { if (it.read) stringResource(Res.string.read) else stringResource(Res.string.new_report) }).joinToString(" · ")
                                                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                            if (issue != null) Column((if (wide) Modifier.width(320.dp) else Modifier.fillMaxWidth()).fillMaxHeight()
                                .background(Color.White).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton({ picked = null }) { Text(if (wide) stringResource(Res.string.close_detail) else stringResource(Res.string.back_to_list)) }
                                IssueDetail(issue, report, desk, actions, perform, formatTime)
                            }
                        }
                    }
                }
            }
            if (editView && actions != null) ViewEditor(desk, view, { editView = false }) { newView ->
                perform { actions.saveView(newView); editView = false; picked = null }
            }
        }
    }
}

private fun location(issue: Issue, desk: Desk) = issue.memberships.entries.joinToString(" · ") { (id, section) ->
    listOfNotNull(desk.projects.find { it.rule.project.id == id }?.rule?.project?.name, section?.name).joinToString(" › ")
}

@Composable
private fun ViewList(views: List<SavedView>, selected: String, onSelect: (String) -> Unit, edit: (() -> Unit)?) {
    (listOf("") + views.map { it.name }).forEach { name ->
        TextButton({ onSelect(name) }) { Text(name.ifEmpty { stringResource(Res.string.my_inbox) }, fontWeight = if (name == selected) FontWeight.Bold else FontWeight.Normal) }
    }
    if (edit != null) TextButton(edit) { Text(stringResource(Res.string.edit_view)) }
}

@Composable
private fun IssueDetail(issue: Issue, report: Report?, desk: Desk, actions: DeskActions?,
    perform: (suspend () -> Unit) -> Unit, formatTime: (Long) -> String) {
    val uri = LocalUriHandler.current
    var body by remember(issue.id) { mutableStateOf("") }
    LaunchedEffect(issue.id, actions) {
        body = if (actions == null) getString(Res.string.sample_body) else try {
            actions.detail(issue.id).ifBlank { getString(Res.string.empty_body) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { describe(e) }
    }
    Text(report?.sources?.joinToString() ?: location(issue, desk), color = teal)
    Text(issue.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    issue.due?.let { Text(stringResource(Res.string.date_due, it)) }
    if (report != null) Text(stringResource(Res.string.detected, formatTime(report.detected)), style = MaterialTheme.typography.bodySmall)
    Text(body.ifEmpty { stringResource(Res.string.loading_body) })
    if (issue.url.startsWith("https://app.asana.com/")) OutlinedButton({ perform { uri.openUri(issue.url) } }) { Text(stringResource(Res.string.open_asana)) }
    if (report != null && actions != null) {
        HorizontalDivider()
        Text(stringResource(Res.string.ai_summary), fontWeight = FontWeight.Bold)
        report.runs.forEach {
            val state = when (it.state) { "queued" -> stringResource(Res.string.queued); "running" -> stringResource(Res.string.running); "done" -> stringResource(Res.string.done); else -> stringResource(Res.string.failed) }
            Text("${it.provider} · $state", color = teal)
            Text(listOfNotNull(it.started?.let(formatTime), it.finished?.let(formatTime)).joinToString(" → "), style = MaterialTheme.typography.bodySmall)
            Text(it.prompt, style = MaterialTheme.typography.bodySmall)
            it.result?.let { result -> Text(result) }
        }
        val initialPrompt = stringResource(Res.string.default_prompt)
        var prompt by remember(report.issue.id) { mutableStateOf(report.runs.firstOrNull()?.prompt ?: initialPrompt) }
        OutlinedTextField(prompt, { prompt = it }, label = { Text(stringResource(Res.string.prompt_label)) })
        Button(onClick = { perform { actions.summarize(issue.id, prompt) } },
            enabled = prompt.isNotBlank() && report.runs.none { it.state in setOf("running", "queued") }) {
            Text(if (report.runs.isEmpty()) stringResource(Res.string.summarize) else stringResource(Res.string.retry_summary))
        }
    }
}
