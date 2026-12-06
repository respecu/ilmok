package com.darkmatter.ilmok.domain

import kotlin.time.Instant

fun validFilterDate(value: String) = Regex("""[0-9]{4}-[0-9]{2}-[0-9]{2}""").matches(value) &&
    runCatching { Instant.parse("${value}T00:00:00Z") }.isSuccess

enum class DueMode { Any, On, Before, After, Missing }

data class DueFilter(val mode: DueMode = DueMode.Any, val date: String = "") {
    fun matches(due: String?) = when (mode) {
        DueMode.Any -> true
        DueMode.Missing -> due == null
        DueMode.On -> due == date
        DueMode.Before -> due != null && due < date
        DueMode.After -> due != null && due > date
    }
}

data class SavedView(
    val name: String,
    val projects: Map<String, Set<String>?> = emptyMap(),
    val completed: Boolean? = false,
    val due: DueFilter = DueFilter(),
    val providerFilters: Map<String, String> = emptyMap(),
    val fieldSelections: Map<String, String?> = emptyMap(),
) {
    fun matches(issue: Issue): Boolean =
        providerFilters.isEmpty() && fieldSelections.all { (key, selected) ->
            val field = issue.fields[key] ?: return@all false
            if (selected == null) field.values.isEmpty() else selected in field.values
        } && due.matches(issue.due) && (completed == null || issue.completed == completed) && (projects.isEmpty() ||
            issue.memberships.any { (project, section) -> project in projects && (projects[project] == null || section?.id in projects[project].orEmpty()) })
}

data class Tracked(
    val rule: TrackingRule,
    val catalog: List<Ref>,
    val lastSuccess: Long?,
    val error: String?,
    val review: ProjectReviewSettings? = null,
)
data class SummaryRun(val id: Long, val provider: String, val prompt: String, val state: String, val result: String?, val started: Long?, val finished: Long?)
data class Report(val issue: Issue, val detected: Long, val read: Boolean, val sources: List<String>, val runs: List<SummaryRun>)
data class Desk(
    val user: Ref? = null, val projects: List<Tracked> = emptyList(), val inbox: List<Issue> = emptyList(),
    val reports: List<Report> = emptyList(), val views: List<SavedView> = emptyList(), val selected: String = "",
    val workspace: WorkspaceKey = WorkspaceKey.allAsana,
    val defaultView: SavedView = SavedView(""),
    val reviewHistory: Map<String, List<ReviewHistory>> = emptyMap(),
    val reviewMemberships: Map<String, Set<String>> = emptyMap(),
) {
    val workspaces get() = projects.mapNotNull { it.rule.workspace }.distinctBy { it.key }.sortedBy { it.name }

    fun workspaceInbox(scope: WorkspaceKey): List<Issue> {
        val ids = workspaceProjects(scope).map { it.rule.project.id }.toSet()
        return inbox.mapNotNull { issue ->
            val memberships = issue.memberships.filterKeys { it in ids }
            if (memberships.isEmpty()) null else issue.copy(memberships = memberships)
        }
    }

    fun workspaceProjects(scope: WorkspaceKey) = projects.filter {
        val key = it.rule.workspace?.key ?: WorkspaceKey.allAsana
        key.provider == scope.provider && (scope.id.isEmpty() || key == scope)
    }

    fun reviewOptions(issue: Issue): List<Tracked> {
        val account = user?.id ?: return emptyList()
        val memberships = reviewMemberships[issue.id] ?: return eligibleReviewProjects(account, issue, projects)
        return eligibleReviewProjects(account, issue.copy(memberships = memberships.associateWith { null }), projects)
    }
}
