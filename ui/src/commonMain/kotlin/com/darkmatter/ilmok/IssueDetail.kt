package com.darkmatter.ilmok

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IssueDetail(
    modifier: Modifier, issue: Issue, report: Report?, desk: Desk, actions: DeskActions?,
    perform: (suspend () -> Unit) -> Unit, formatTime: (Long) -> String, split: Boolean, onClose: () -> Unit,
) {
    val uri = LocalUriHandler.current
    var body by remember(issue.id) { mutableStateOf("") }
    LaunchedEffect(issue.id, actions) {
        body = if (actions == null) getString(Res.string.sample_body) else try {
            actions.detail(issue.id).ifBlank { getString(Res.string.empty_body) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { describe(e) }
    }
    Panel(modifier.fillMaxHeight()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.regular, vertical = Space.small),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Glyph(Symbol.Note, tint = MaterialTheme.colorScheme.primary)
            SectionTitle(stringResource(Res.string.task_detail), Modifier.weight(1f))
            IconAction(stringResource(if (split) Res.string.close_detail else Res.string.back_to_list),
                if (split) Symbol.Close else Symbol.Back, onClose)
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        key(issue.id) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(Space.regular),
                verticalArrangement = Arrangement.spacedBy(Space.regular)) {
                Tag(stringResource(if (issue.completed) Res.string.done else Res.string.open_tasks),
                    if (issue.completed) Tone.Success else Tone.Neutral)
                Text(issue.title, style = MaterialTheme.typography.titleLarge)
                val path = report?.sources?.joinToString(" · ") ?: location(issue, desk)
                if (path.isNotBlank()) DetailProperty(Symbol.Projects, path)
                issue.due?.let { DetailProperty(Symbol.Calendar, stringResource(Res.string.date_due, it)) }
                for ((key, field) in issue.fields) {
                    val values = field.values.values.map { fieldValue(key, it) }
                    if (values.isNotEmpty()) Caption(stringResource(Res.string.field_and_value,
                        fieldName(key, field.name), values.joinToString(", ")))
                }
                report?.let { DetailProperty(Symbol.Clock, stringResource(Res.string.detected, formatTime(it.detected))) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Caption(stringResource(Res.string.description))
                Text(body.ifEmpty { stringResource(Res.string.loading_body) }, style = MaterialTheme.typography.bodyMedium)
                if (issue.url.startsWith("https://app.asana.com/"))
                    Action(stringResource(Res.string.open_asana), Symbol.External, { perform { uri.openUri(issue.url) } })
                IssueCodeReview(issue, desk, actions, formatTime)
                if (report != null && actions != null) SummarySection(report, formatTime) { prompt ->
                    perform { actions.summarize(issue.id, prompt) }
                }
            }
        }
    }
}

@Composable
private fun DetailProperty(icon: Symbol, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Glyph(icon, Modifier.size(Layout.smallIcon), MaterialTheme.colorScheme.onSurfaceVariant)
        Caption(value)
    }
}

@Composable
private fun SummarySection(report: Report, formatTime: (Long) -> String, summarize: (String) -> Unit) {
    val initial = stringResource(Res.string.default_prompt)
    var prompt by remember(report.issue.id) { mutableStateOf(report.runs.firstOrNull()?.prompt ?: initial) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Glyph(Symbol.Spark, tint = MaterialTheme.colorScheme.primary)
            SectionTitle(stringResource(Res.string.ai_summary))
        }
        report.runs.forEach { run ->
            val state = when (run.state) { "queued" -> Res.string.queued; "running" -> Res.string.running; "done" -> Res.string.done; else -> Res.string.failed }
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.shapes.medium)
                .padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Text(stringResource(Res.string.run_status, run.provider, stringResource(state)), style = MaterialTheme.typography.titleSmall)
                val started = run.started?.let(formatTime)
                val finished = run.finished?.let(formatTime)
                val times = if (started != null && finished != null) stringResource(Res.string.started_finished, started, finished)
                    else started ?: finished
                if (times != null) Caption(times)
                Caption(run.prompt)
                run.result?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        OutlinedTextField(prompt, { prompt = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(Res.string.prompt_label)) })
        Action(stringResource(if (report.runs.isEmpty()) Res.string.summarize else Res.string.retry_summary), Symbol.Spark,
            { summarize(prompt) }, primary = true, enabled = prompt.isNotBlank() && report.runs.none { it.state == "running" || it.state == "queued" })
    }
}
