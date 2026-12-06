package com.darkmatter.ilmok.domain

data class Ref(val id: String, val name: String)

data class IssueField(val name: String, val values: Map<String, String>)

data class WorkspaceKey(val provider: String, val id: String) {
    companion object {
        val allAsana = WorkspaceKey("asana", "")
        fun asana(id: String) = WorkspaceKey("asana", id)
    }
}

data class Workspace(val key: WorkspaceKey, val name: String)

data class Issue(
    val id: String,
    val title: String,
    val assignee: String?,
    val completed: Boolean,
    val memberships: Map<String, Ref?>,
    val due: String? = null,
    val url: String = "",
    val fields: Map<String, IssueField> = emptyMap(),
)

data class TrackingRule(
    val account: String,
    val project: Ref,
    val sections: Set<String>? = null, // null includes future sections and unsectioned tasks.
    val popup: Boolean = true,
    val ai: Boolean = false,
    val prompt: String = "",
    val revision: Long = 0,
    val workspace: Workspace? = null,
)

data class Snapshot(val observed: Set<String>, val mine: List<Issue>, val candidates: List<Issue>)

/** Called only with a complete, unfiltered project snapshot. History includes departed issues. */
fun evaluate(rule: TrackingRule, issues: List<Issue>, previouslySeen: Set<String>, baselineReady: Boolean): Snapshot {
    val unique = issues.associateBy { it.id }
    val mine = unique.values.filter { issue ->
        issue.assignee == rule.account && (rule.sections == null || issue.memberships[rule.project.id]?.id in rule.sections)
    }
    val candidates = mine.filter { baselineReady && !it.completed && it.id !in previouslySeen }
    return Snapshot(unique.keys, mine, candidates)
}
