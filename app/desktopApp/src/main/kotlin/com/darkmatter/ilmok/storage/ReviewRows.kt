package com.darkmatter.ilmok.storage

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.darkmatter.ilmok.application.Failure
import com.darkmatter.ilmok.domain.*

@Entity(indices = [Index("rootPath", unique = true)])
data class LocalRepositoryRow(@PrimaryKey val id: String, val name: String, val rootPath: String) {
    fun repository() = LocalRepository(id, name, rootPath)
}

@Entity(primaryKeys = ["account", "provider", "workspace", "project"])
data class ProjectReviewRow(
    val account: String,
    val provider: String,
    val workspace: String,
    val project: String,
    val enabled: Boolean,
    val defaultRepositoryId: String?,
    val defaultAgent: String,
    val instructions: String,
) {
    fun settings(repositories: List<LocalRepository>) = ProjectReviewSettings(
        ReviewProjectKey(account, WorkspaceKey(provider, workspace), project), enabled,
        repositories, defaultRepositoryId, ReviewAgent.valueOf(defaultAgent), instructions,
    )

    companion object {
        fun from(settings: ProjectReviewSettings) = ProjectReviewRow(
            settings.project.account, settings.project.workspace.provider, settings.project.workspace.id,
            settings.project.project, settings.enabled, settings.defaultRepositoryId, settings.defaultAgent.name,
            settings.instructions,
        )
    }
}

@Entity(
    primaryKeys = ["account", "provider", "workspace", "project", "repositoryId"],
    foreignKeys = [
        ForeignKey(
            entity = ProjectReviewRow::class,
            parentColumns = ["account", "provider", "workspace", "project"],
            childColumns = ["account", "provider", "workspace", "project"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(entity = LocalRepositoryRow::class, parentColumns = ["id"], childColumns = ["repositoryId"]),
    ],
    indices = [Index("repositoryId")],
)
data class ProjectRepositoryRow(
    val account: String,
    val provider: String,
    val workspace: String,
    val project: String,
    val repositoryId: String,
)

@Entity(indices = [Index("account", "provider", "issueId")])
data class ReviewRequestRow(
    @PrimaryKey val id: String,
    val account: String,
    val provider: String,
    val workspace: String,
    val project: String,
    val issueId: String,
    val repositoryId: String,
    val repositoryName: String,
    val repositoryRootPath: String,
    val commitSha: String,
    val title: String,
    val body: String,
    val instructions: String,
    val createdAt: Long,
) {
    fun request() = ReviewRequest(id, ReviewProjectKey(account, WorkspaceKey(provider, workspace), project), issueId,
        LocalRepository(repositoryId, repositoryName, repositoryRootPath), commitSha, ReviewIssueInput(title, body),
        instructions, createdAt)

    companion object {
        fun from(request: ReviewRequest) = with(request) {
            ReviewRequestRow(id, project.account, project.workspace.provider, project.workspace.id, project.project,
                issueId, repository.id, repository.name, repository.rootPath, commitSha, input.title, input.body,
                instructions, createdAt)
        }
    }
}

@Entity(
    primaryKeys = ["requestId", "agent", "attempt"],
    foreignKeys = [ForeignKey(
        entity = ReviewRequestRow::class,
        parentColumns = ["id"],
        childColumns = ["requestId"],
        onDelete = ForeignKey.CASCADE,
    )],
    indices = [Index("state", "requestId")],
)
data class ReviewAttemptRow(
    val requestId: String,
    val agent: String,
    val role: String,
    val attempt: Int,
    val state: String,
    val result: String?,
    val failure: String?,
    val startedAt: Long?,
    val finishedAt: Long?,
) {
    fun attempt() = ReviewAttempt(requestId, ReviewAgent.valueOf(agent), role, attempt, ReviewState.valueOf(state),
        result, failure?.let(Failure::valueOf), startedAt, finishedAt)

    companion object {
        fun from(attempt: ReviewAttempt) = with(attempt) {
            ReviewAttemptRow(requestId, agent.name, role, this.attempt, state.name, result, failure?.name, startedAt, finishedAt)
        }
    }
}
