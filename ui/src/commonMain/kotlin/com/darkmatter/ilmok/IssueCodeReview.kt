package com.darkmatter.ilmok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IssueCodeReview(issue: Issue, desk: Desk, actions: ReviewActions?, formatTime: (Long) -> String) {
    val reviewIssue = desk.inbox.firstOrNull { it.id == issue.id } ?: issue
    val projects = desk.reviewOptions(reviewIssue)
    val history = desk.reviewHistory[issue.id].orEmpty()
    val canStart = projects.isNotEmpty() && actions != null
    if (!canStart && history.isEmpty()) return

    var picker by remember(issue.id) { mutableStateOf(false) }
    LaunchedEffect(canStart) { if (!canStart) picker = false }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    if (canStart) Action(stringResource(Res.string.review_start), Symbol.Spark, { picker = true }, primary = true)
    if (picker && canStart) ReviewPicker(issue.id, projects, checkNotNull(actions)) { picker = false }
    if (history.isEmpty()) return

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Glyph(Symbol.Reports, tint = MaterialTheme.colorScheme.primary)
        SectionTitle(stringResource(Res.string.review_history))
    }
    for (entry in history.sortedByDescending { it.request.createdAt }) key(entry.request.id) {
        val projectName = desk.projects.firstOrNull { it.rule.reviewProjectKey() == entry.request.project }
            ?.rule?.project?.name ?: entry.request.project.project
        ReviewHistoryCard(entry, projectName, actions, formatTime)
    }
}

@Composable
private fun ReviewHistoryCard(
    history: ReviewHistory, projectName: String, actions: ReviewActions?, formatTime: (Long) -> String,
) {
    var expanded by remember { mutableStateOf(false) }
    val request = history.request
    val latest = history.latestAttempts
    Panel(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            Text(request.repository.name, style = MaterialTheme.typography.titleSmall)
            Caption(stringResource(Res.string.field_and_value, projectName, formatTime(request.createdAt)))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                for (attempt in latest) {
                    Tag(stringResource(Res.string.run_status, attempt.agent.label(), stringResource(attempt.state.label())),
                        if (attempt.state == ReviewState.SUCCEEDED) Tone.Success else Tone.Neutral)
                }
            }
            TextButton({ expanded = !expanded }) {
                Text(stringResource(if (expanded) Res.string.review_hide_run else Res.string.review_show_run))
            }
            if (expanded) {
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        ReviewValue(stringResource(Res.string.review_commit), request.commitSha)
                        ReviewValue(stringResource(Res.string.review_input_title), request.input.title)
                        ReviewValue(stringResource(Res.string.review_input_body),
                            request.input.body.ifEmpty { stringResource(Res.string.empty_body) })
                        ReviewValue(stringResource(Res.string.review_instructions), request.instructions)
                    }
                }
                for (attempt in latest) key(attempt.agent) {
                    ReviewAgentHistory(attempt, history.attempts.filter { it.agent == attempt.agent }, actions)
                }
            }
        }
    }
}

@Composable
private fun ReviewAgentHistory(latest: ReviewAttempt, attempts: List<ReviewAttempt>, actions: ReviewActions?) {
    val name = latest.agent.label()
    val scope = rememberCoroutineScope()
    var retrying by remember(latest.attempt) { mutableStateOf(false) }
    var error by remember(latest.attempt) { mutableStateOf("") }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Text(name, style = MaterialTheme.typography.titleSmall)
    if (latest.role.isNotEmpty()) {
        SelectionContainer { ReviewValue(stringResource(Res.string.review_role, name), latest.role) }
    }
    for (attempt in attempts.sortedByDescending { it.attempt }) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
            Caption(stringResource(Res.string.review_attempt, attempt.attempt))
            Tag(stringResource(attempt.state.label()), if (attempt.state == ReviewState.SUCCEEDED) Tone.Success else Tone.Neutral)
        }
        attempt.failure?.let { failure ->
            val text = when (failure) {
                com.darkmatter.ilmok.application.Failure.AsanaHttp,
                com.darkmatter.ilmok.application.Failure.AsanaLimit -> Res.string.sync_failed
                else -> failure.reviewResource()
            }
            Notice(stringResource(text))
        }
        attempt.result?.let { result ->
            SelectionContainer { Text(result, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    if (actions != null && (latest.state == ReviewState.FAILED || latest.state == ReviewState.INTERRUPTED)) {
        Action(stringResource(Res.string.review_retry_agent, name), Symbol.Sync, {
            if (!retrying) {
                retrying = true
                scope.launch {
                    error = ""
                    try {
                        actions.retryReview(latest.requestId, latest.agent, latest.attempt)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = describeReview(e)
                    } finally {
                        retrying = false
                    }
                }
            }
        }, enabled = !retrying)
    }
    if (error.isNotBlank()) Notice(error)
}

private fun ReviewState.label() = when (this) {
    ReviewState.QUEUED -> Res.string.queued
    ReviewState.RUNNING -> Res.string.running
    ReviewState.SUCCEEDED -> Res.string.review_success
    ReviewState.FAILED -> Res.string.failed
    ReviewState.INTERRUPTED -> Res.string.review_interrupted
}
