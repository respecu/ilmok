package com.darkmatter.ilmok

import androidx.compose.runtime.Composable
import com.darkmatter.ilmok.application.*
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.*

private fun Failure.resource() = when (this) {
    Failure.Operation -> Res.string.unknown_error
    Failure.Connect -> Res.string.connect_first
    Failure.CredentialRead -> Res.string.vault_read
    Failure.LocalDatabaseRead -> Res.string.local_database_read
    Failure.AgentPathInvalid -> Res.string.agent_path_invalid
    Failure.AgentSettingsRead -> Res.string.agent_settings_read_error
    Failure.AgentSettingsWrite -> Res.string.agent_settings_write_error
    Failure.AgentChatBusy -> Res.string.agent_chat_busy
    Failure.CredentialWrite -> Res.string.vault_write
    Failure.Popup -> Res.string.popup_failed
    Failure.Reassigned -> Res.string.not_assigned
    Failure.SummaryDisabled -> Res.string.ai_disabled
    Failure.PromptConflict -> Res.string.prompt_conflict
    Failure.CliMissing -> Res.string.cli_missing
    Failure.CliTimeout -> Res.string.cli_timeout
    Failure.CliAuth -> Res.string.cli_auth
    Failure.CliExit -> Res.string.cli_exit
    Failure.CliEmpty -> Res.string.cli_empty
    Failure.AsanaAuth -> Res.string.asana_auth
    Failure.AsanaForbidden -> Res.string.asana_forbidden
    Failure.AsanaLimit -> Res.string.asana_limit
    Failure.AsanaHttp -> Res.string.asana_http
    Failure.Pagination -> Res.string.asana_paging
    Failure.Network -> Res.string.sync_failed
    Failure.SummaryBusy -> Res.string.busy_summary
    Failure.ReviewUnavailable -> Res.string.review_unavailable
    Failure.ReviewDisabled -> Res.string.review_disabled
    Failure.ReviewRepositoryUnavailable -> Res.string.review_repository_unavailable
    Failure.ReviewInterrupted -> Res.string.interrupted
    Failure.ReviewInvalidInput -> Res.string.review_invalid_input
    Failure.GitMissing -> Res.string.review_git_missing
    Failure.GitNotRepository -> Res.string.review_git_not_repository
    Failure.GitNoCommit -> Res.string.review_git_no_commit
    Failure.GitPathUnavailable -> Res.string.review_git_path_unavailable
    Failure.GitCommitUnavailable -> Res.string.review_git_commit_unavailable
    Failure.GitReadFailed -> Res.string.review_git_read_failed
    Failure.CliUnsupported -> Res.string.review_cli_unsupported
}

internal fun Failure.reviewResource() = when (this) {
    Failure.CliMissing -> Res.string.review_cli_missing
    Failure.CliTimeout -> Res.string.review_cli_timeout
    Failure.CliAuth -> Res.string.review_cli_auth
    Failure.CliExit -> Res.string.review_cli_exit
    Failure.CliEmpty -> Res.string.review_cli_empty
    else -> resource()
}

internal suspend fun describeReview(error: Throwable): String {
    val failure = error as? AppFailure ?: return getString(Res.string.unknown_error)
    val resource = failure.reason.reviewResource()
    return failure.argument?.let { getString(resource, it) } ?: getString(resource)
}

@Composable
internal fun agentChatFailureMessage(reason: Failure): String = stringResource(when (reason) {
    Failure.CliUnsupported -> Res.string.agent_chat_cli_unsupported
    Failure.ReviewInterrupted -> Res.string.agent_chat_interrupted
    else -> reason.reviewResource()
})

suspend fun describe(error: Throwable, fallback: Failure = Failure.Operation): String {
    val failure = error as? AppFailure
    val resource = (failure?.reason ?: fallback).resource()
    return failure?.argument?.let { getString(resource, it) } ?: getString(resource)
}

@Composable
fun statusMessage(error: AppFailure): String = error.argument?.let {
    stringResource(error.reason.resource(), it)
} ?: stringResource(error.reason.resource())

data class TrayLabels(val application: String, val open: String, val sync: String, val waiting: String, val quit: String)
suspend fun trayLabels() = TrayLabels(getString(Res.string.app_name), getString(Res.string.inbox_open),
    getString(Res.string.sync_now), getString(Res.string.awaiting_baseline), getString(Res.string.quit))
