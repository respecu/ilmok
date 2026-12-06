package com.darkmatter.ilmok

import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun location(issue: Issue, desk: Desk) = issue.memberships.entries.joinToString(" · ") { (id, section) ->
    listOfNotNull(desk.projects.find { it.rule.project.id == id }?.rule?.project?.name, section?.name).joinToString(" › ")
}

@Composable
internal fun TaskList(
    modifier: Modifier, desk: Desk, rows: List<Issue>, reports: Map<String, Report>?,
    selected: String?, query: String, changeQuery: (String) -> Unit, formatTime: (Long) -> String,
    syncing: Boolean, sync: (() -> Unit)?, openSettings: (() -> Unit)?,
    filters: (@Composable () -> Unit)?, select: (String) -> Unit,
) {
    Panel(modifier.fillMaxHeight()) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val full = maxWidth >= Layout.fullTable
            val inlineSearch = maxWidth >= Layout.inlineSearch
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(Space.regular), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    Glyph(if (reports == null) Symbol.List else Symbol.Reports, tint = MaterialTheme.colorScheme.primary)
                    SectionTitle(stringResource(if (reports == null) Res.string.work_list else Res.string.report_history))
                    Tag(stringResource(Res.string.item_count, rows.size))
                    if (inlineSearch) Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                        SearchBox(query, changeQuery, stringResource(Res.string.search_title), Modifier.widthIn(max = Layout.search).fillMaxWidth())
                    } else Spacer(Modifier.weight(1f))
                    if (sync != null) Action(stringResource(if (syncing) Res.string.sync_progress else Res.string.sync_now),
                        Symbol.Sync, sync, enabled = !syncing)
                }
                if (!inlineSearch) Box(Modifier.fillMaxWidth().padding(start = Space.regular, end = Space.regular, bottom = Space.medium)) {
                    SearchBox(query, changeQuery, stringResource(Res.string.search_title), Modifier.fillMaxWidth())
                }
                filters?.invoke()
                if (rows.isEmpty()) {
                    val empty = when {
                        query.isNotBlank() -> Res.string.no_search_results
                        reports != null -> Res.string.empty_reports
                        desk.user == null -> Res.string.connect_first
                        desk.projects.isEmpty() -> Res.string.track_first
                        desk.projects.all { it.lastSuccess == null } && desk.projects.any { it.error == null } -> Res.string.initial_sync
                        else -> Res.string.no_matches
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Column(Modifier.fillMaxWidth().padding(Space.large), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                        IconTile(if (reports == null) Symbol.Inbox else Symbol.Reports)
                        Text(stringResource(empty), style = MaterialTheme.typography.bodyMedium)
                        if (openSettings != null && desk.projects.isEmpty() && query.isBlank())
                            Action(stringResource(Res.string.open_settings), Symbol.Settings, openSettings, primary = true)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = Space.regular, vertical = Space.small), verticalAlignment = Alignment.CenterVertically) {
                        Caption(stringResource(Res.string.task_title), Modifier.weight(1f))
                        if (full) Caption(stringResource(Res.string.task_location), Modifier.weight(Layout.projectColumnWeight))
                        Caption(stringResource(if (reports == null) Res.string.deadline else Res.string.detection_time), Modifier.width(Layout.dateColumn))
                    }
                    LazyColumn(Modifier.fillMaxWidth()) {
                        items(rows, key = { it.id }) { issue ->
                            val history = reports?.get(issue.id)
                            TaskRow(issue, history, history?.sources?.joinToString(" · ") ?: location(issue, desk),
                                history?.let { formatTime(it.detected) } ?: issue.due, issue.id == selected, full) { select(issue.id) }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskRow(issue: Issue, report: Report?, path: String, date: String?, selected: Boolean, full: Boolean, select: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    val background = when { selected -> colors.primaryContainer; hovered || focused -> colors.surfaceVariant; else -> colors.surface }
    val isNew = report?.read == false
    Row(Modifier.fillMaxWidth().background(background)
        .selectable(selected = selected, interactionSource = source, onClick = select)
        .then(if (focused) Modifier.border(Space.line, colors.primary) else Modifier)
        .heightIn(min = Layout.rowHeight).padding(horizontal = Space.regular, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).padding(end = Space.small), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Glyph(if (issue.completed) Symbol.Check else if (report == null) Symbol.Note else Symbol.Reports,
                tint = if (selected || isNew) colors.primary else colors.onSurfaceVariant)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(issue.title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!full && path.isNotBlank()) Caption(path, maxLines = 1)
                if (issue.completed || report != null)
                    Tag(stringResource(if (issue.completed) Res.string.done else if (isNew) Res.string.new_report else Res.string.read),
                        if (isNew) Tone.Accent else Tone.Neutral)
            }
        }
        if (full) Caption(path, Modifier.weight(Layout.projectColumnWeight).padding(end = Space.small), maxLines = 2)
        Row(Modifier.width(Layout.dateColumn), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.tiny)) {
            if (date != null) Glyph(if (report == null) Symbol.Calendar else Symbol.Clock,
                Modifier.size(Layout.smallIcon), colors.onSurfaceVariant)
            Caption(date ?: stringResource(Res.string.no_deadline), maxLines = 2)
        }
    }
}
