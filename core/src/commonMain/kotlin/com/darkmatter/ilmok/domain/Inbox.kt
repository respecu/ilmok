package com.darkmatter.ilmok.domain

data class SavedView(val name: String, val projects: Map<String, Set<String>?> = emptyMap(), val completed: Boolean? = false) {
    fun matches(issue: Issue): Boolean =
        (completed == null || issue.completed == completed) && (projects.isEmpty() ||
            issue.memberships.any { (project, section) -> project in projects && (projects[project] == null || section?.id in projects[project].orEmpty()) })
}

data class Tracked(val rule: TrackingRule, val catalog: List<Ref>, val lastSuccess: Long?, val error: String?)
data class SummaryRun(val id: Long, val provider: String, val prompt: String, val state: String, val result: String?, val started: Long?, val finished: Long?)
data class Report(val issue: Issue, val detected: Long, val read: Boolean, val sources: List<String>, val runs: List<SummaryRun>)
data class Desk(
    val user: Ref? = null, val projects: List<Tracked> = emptyList(), val inbox: List<Issue> = emptyList(),
    val reports: List<Report> = emptyList(), val views: List<SavedView> = emptyList(), val selected: String = "",
)
