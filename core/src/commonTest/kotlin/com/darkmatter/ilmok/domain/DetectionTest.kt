package com.darkmatter.ilmok.domain

import kotlin.test.*

class DetectionTest {
    private val qa = Ref("qa", "검수 요청")
    private val other = Ref("backlog", "대기")
    private val rule = TrackingRule("me", Ref("p", "웹 QA"), sections = setOf(qa.id))

    private fun issue(id: Int, owner: String? = "me", section: Ref = qa) =
        Issue(id.toString(), "QA $id", owner, false, mapOf("p" to section))

    @Test fun baselineReassignmentNewIssueAndReplay() {
        val first = (1..8).map { issue(it) } + issue(9, "colleague")
        val baseline = evaluate(rule, first, emptySet(), baselineReady = false)
        assertEquals(8, baseline.mine.size)
        assertTrue(baseline.candidates.isEmpty())
        val next = (1..10).map { issue(it) }
        val update = evaluate(rule, next, baseline.observed, baselineReady = true)
        assertEquals(10, update.mine.size)
        assertEquals(listOf("10"), update.candidates.map { it.id })
        val replay = evaluate(rule, next, baseline.observed + update.observed, true)
        assertEquals(10, replay.mine.size)
        assertTrue(replay.candidates.isEmpty())
    }

    @Test fun sectionIsSpecificToProjectAndSeenSurvivesAbsence() {
        val outside = issue(1, section = other).copy(memberships = mapOf("p" to other, "second" to qa))
        val first = evaluate(rule, listOf(outside, issue(2, null)), emptySet(), true)
        assertTrue(first.mine.isEmpty())
        assertEquals(setOf("1", "2"), first.observed)
        val moved = evaluate(rule, listOf(issue(1), issue(1), issue(2)), first.observed, true)
        assertEquals(2, moved.mine.size)
        assertTrue(moved.candidates.isEmpty())
        val completed = evaluate(rule, listOf(issue(3).copy(completed = true)), emptySet(), true)
        assertEquals(1, completed.mine.size)
        assertTrue(completed.candidates.isEmpty())
    }
}
