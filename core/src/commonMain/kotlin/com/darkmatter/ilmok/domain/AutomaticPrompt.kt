package com.darkmatter.ilmok.domain

fun automaticPrompt(rules: List<TrackingRule>, memberships: Set<String>): String? {
    val involved = rules.filter { it.project.id in memberships }
    if (involved.isEmpty() || involved.any { !it.ai }) return null
    return involved.map { it.prompt }.distinct().singleOrNull()?.takeIf { it.isNotBlank() }
}
