package com.darkmatter.ilmok

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ReviewProjectEditor(track: Tracked, actions: ReviewActions, close: () -> Unit) {
    val key = track.review?.project ?: track.rule.reviewProjectKey()
    if (key == null) {
        Caption(stringResource(Res.string.review_workspace_required))
        TextButton(close) { Text(stringResource(Res.string.close)) }
        return
    }
    val saved = track.review ?: ProjectReviewSettings(key)
    val defaultInstructions = stringResource(Res.string.review_instructions_default)
    var enabled by remember(key) { mutableStateOf(saved.enabled) }
    var defaultRepositoryId by remember(key) { mutableStateOf(saved.defaultRepositoryId) }
    val repository = saved.repositories.find { it.id == defaultRepositoryId } ?: saved.defaultRepository
    var agent by remember(key) { mutableStateOf(saved.defaultAgent) }
    var instructions by remember(key) { mutableStateOf(saved.instructions.ifBlank { defaultInstructions }) }
    var busy by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    fun change(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            error = ""
            try {
                operation()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describeReview(e)
            } finally {
                busy = false
            }
        }
    }
    Check(stringResource(Res.string.review_enable), enabled, enabled = !busy) { enabled = it }
    OutlinedTextField(
        instructions, { instructions = it }, Modifier.fillMaxWidth(), enabled = !busy,
        label = { Text(stringResource(Res.string.review_instructions)) },
    )
    ReviewChoice(stringResource(Res.string.review_default_agent), agent, ReviewAgent.entries, { it.label() },
        { agent = it }, enabled = !busy)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    if (saved.repositories.isEmpty()) Caption(stringResource(Res.string.review_repositories_empty))
    for (linked in saved.repositories) {
        Column(Modifier.fillMaxWidth()) {
            Text(linked.name, style = MaterialTheme.typography.titleSmall)
            Caption(linked.rootPath)
            TextButton({ change { actions.detachReviewRepository(key, linked.id) } }, enabled = !busy) {
                Text(stringResource(Res.string.review_detach_repository, linked.name))
            }
        }
    }
    Action(stringResource(Res.string.review_attach_repository), Symbol.Link,
        { change { actions.attachReviewRepository(key) } }, enabled = !busy)
    if (repository != null && saved.repositories.size > 1) {
        ReviewChoice(stringResource(Res.string.review_default_repository), repository, saved.repositories,
            { it.name }, { defaultRepositoryId = it.id }, enabled = !busy, description = { it.rootPath })
    }
    if (error.isNotBlank()) Notice(error)
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Action(stringResource(Res.string.review_save_settings), Symbol.Check, {
            val settings = saved.copy(enabled = enabled, defaultRepositoryId = repository?.id,
                defaultAgent = agent, instructions = instructions)
            change { actions.saveReviewProject(settings); close() }
        }, primary = true, enabled = !busy && (!enabled || instructions.isNotBlank()))
        TextButton(close, enabled = !busy) { Text(stringResource(Res.string.close)) }
    }
}
