package com.darkmatter.ilmok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.design.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ReviewPicker(issueId: String, projects: List<Tracked>, actions: ReviewActions, close: () -> Unit) {
    var projectKey by remember { mutableStateOf<ReviewProjectKey?>(null) }
    val track = projects.find { it.review?.project == projectKey } ?: projects.singleOrNull()
    if (track == null) {
        AlertDialog(onDismissRequest = close, title = { Text(stringResource(Res.string.review_choose_project)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    projects.forEach { choice ->
                        Action(choice.rule.project.name, Symbol.Projects, { projectKey = choice.review?.project })
                        choice.rule.workspace?.name?.let { Caption(it) }
                    }
                }
            }, confirmButton = { TextButton(close) { Text(stringResource(Res.string.cancel)) } })
        return
    }
    val settings = checkNotNull(track.review)
    val project = settings.project
    var repositoryId by remember(project) { mutableStateOf(settings.defaultRepositoryId) }
    val repository = settings.repositories.find { it.id == repositoryId }
        ?: checkNotNull(settings.defaultRepository)
    val defaultInstructions = stringResource(Res.string.review_instructions_default)
    var instructions by remember(project) { mutableStateOf(settings.instructions.ifBlank { defaultInstructions }) }
    var agent by remember(project) { mutableStateOf(settings.defaultAgent) }
    var trio by remember { mutableStateOf(false) }
    val initialRoles = mapOf(
        ReviewAgent.CLAUDE to stringResource(Res.string.review_role_claude),
        ReviewAgent.CODEX to stringResource(Res.string.review_role_codex),
        ReviewAgent.ANTIGRAVITY to stringResource(Res.string.review_role_antigravity),
    )
    var roles by remember { mutableStateOf(initialRoles) }
    var refresh by remember(project, repository) { mutableIntStateOf(0) }
    var preview by remember(project, repository, refresh) { mutableStateOf<ReviewPreview?>(null) }
    var error by remember(project, repository, refresh) { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(issueId, project, repository, refresh, actions) {
        try {
            val candidate = actions.prepareReview(issueId, project, repository.id)
            if (candidate.project != project || candidate.repository != repository || candidate.issueId != issueId) {
                throw AppFailure(Failure.ReviewInvalidInput)
            }
            preview = candidate
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = describeReview(e)
        }
    }
    AlertDialog(
        onDismissRequest = { if (!submitting) close() },
        icon = { Glyph(Symbol.Spark) },
        title = { Text(stringResource(Res.string.review_start)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                Caption(stringResource(Res.string.review_data_notice))
                ReviewChoice(stringResource(Res.string.review_choose_project), track, projects,
                    { it.rule.project.name }, { projectKey = it.review?.project }, enabled = !submitting,
                    description = { it.rule.workspace?.name.orEmpty() })
                ReviewChoice(stringResource(Res.string.review_repository), repository, settings.repositories,
                    { it.name }, { repositoryId = it.id }, enabled = !submitting, description = { it.rootPath })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    FilterChip(!trio, { trio = false }, { Text(stringResource(Res.string.review_single)) }, enabled = !submitting)
                    FilterChip(trio, { trio = true }, { Text(stringResource(Res.string.review_trio)) }, enabled = !submitting)
                }
                if (!trio) {
                    ReviewChoice(stringResource(Res.string.review_agent), agent, ReviewAgent.entries,
                        { it.label() }, { agent = it }, enabled = !submitting)
                }
                OutlinedTextField(
                    instructions, { instructions = it }, Modifier.fillMaxWidth(), enabled = !submitting,
                    label = { Text(stringResource(Res.string.review_instructions)) },
                )
                if (trio) for (participant in ReviewAgent.entries) {
                    OutlinedTextField(
                        roles.getValue(participant), { roles = roles + (participant to it) }, Modifier.fillMaxWidth(),
                        enabled = !submitting,
                        label = { Text(stringResource(Res.string.review_role, participant.label())) },
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val displayed = preview
                if (displayed != null) ReviewPreviewContent(displayed)
                else if (error.isBlank()) Caption(stringResource(Res.string.review_preview_loading))
                if (error.isNotBlank()) Notice(error)
                if (displayed != null || error.isNotBlank()) Action(
                    stringResource(Res.string.review_refresh_preview), Symbol.Sync,
                    { refresh++ }, enabled = !submitting,
                )
            }
        },
        confirmButton = {
            Action(stringResource(Res.string.review_run), Symbol.Check, {
                val submitted = preview
                if (submitted != null && submitted.fileCount > 0 && !submitting) {
                    val submittedInstructions = instructions
                    val submittedRoles = if (trio) roles else mapOf(agent to "")
                    submitting = true
                    scope.launch {
                        error = ""
                        try {
                            actions.runReview(submitted, submittedInstructions, submittedRoles)
                            close()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = describeReview(e)
                        } finally {
                            submitting = false
                        }
                    }
                }
            }, primary = true, enabled = (preview?.fileCount ?: 0) > 0 && !submitting && instructions.isNotBlank() &&
                (!trio || roles.values.all { it.isNotBlank() }))
        },
        dismissButton = { TextButton(close, enabled = !submitting) { Text(stringResource(Res.string.cancel)) } },
    )
}

@Composable
private fun ReviewPreviewContent(preview: ReviewPreview) {
    SelectionContainer {
        Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
            ReviewValue(stringResource(Res.string.review_commit), preview.commitSha)
            if (preview.fileCount == 0) {
                Notice(stringResource(Res.string.review_context_empty))
            } else {
                Caption(stringResource(Res.string.review_context_files, preview.fileCount))
                if (preview.isPartial) Caption(stringResource(Res.string.review_context_partial))
            }
            ReviewValue(stringResource(Res.string.review_input_title), preview.input.title)
            ReviewValue(stringResource(Res.string.review_input_body),
                preview.input.body.ifEmpty { stringResource(Res.string.empty_body) })
        }
    }
}
