package com.darkmatter.ilmok.application

import com.darkmatter.ilmok.domain.*

class SummarizeIssue(private val source: IssueSource, private val runner: AgentRunner) {
    suspend operator fun invoke(account: String, id: String, prompt: String, manual: Boolean,
        currentRules: suspend () -> List<TrackingRule>): String {
        val (issue, body) = source.detail(id)
        if (issue.assignee != account) throw AppFailure(Failure.Reassigned)
        val rules = currentRules().filter { it.project.id in issue.memberships }
        if (rules.none { it.ai }) throw AppFailure(Failure.SummaryDisabled)
        if (!manual && automaticPrompt(rules, issue.memberships.keys) != prompt) throw AppFailure(Failure.PromptConflict)
        return runner.summarize(prompt, issue.title, body)
    }
}
