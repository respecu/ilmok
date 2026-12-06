package com.darkmatter.ilmok.domain

import com.darkmatter.ilmok.asana.AsanaFields
import kotlin.test.*

class InboxFiltersTest {
    @Test fun deadlineAndProjectPredicatesCombine() {
        val issue = Issue("a", "QA", "me", false, mapOf("p" to Ref("s", "QA")), "2028-02-29")
        val view = SavedView("QA", mapOf("p" to setOf("s")), due = DueFilter(DueMode.On, "2028-02-29"))
        assertTrue(view.matches(issue))
        assertFalse(view.matches(issue.copy(completed = true)))
        assertFalse(view.matches(issue.copy(memberships = mapOf("p" to null))))
        assertFalse(view.copy(due = DueFilter(DueMode.Before, "2028-02-29")).matches(issue))
        assertTrue(view.copy(due = DueFilter(DueMode.After, "2028-02-28")).matches(issue))
        assertTrue(view.copy(due = DueFilter(DueMode.Missing)).matches(issue.copy(due = null)))
    }

    @Test fun absentFieldsAndUnsetFieldsAreDifferent() {
        assertTrue(validFilterDate("2028-02-29"))
        assertFalse(validFilterDate("2027-02-29"))
        val task = Issue("t", "QA", "me", false, emptyMap(), fields = mapOf(
            "custom:123" to IssueField("Priority", mapOf("high" to "High", "next" to "Next")),
            "custom:456" to IssueField("Owner", emptyMap())))
        val view = SavedView("fixture", fieldSelections = mapOf("custom:123" to "high", "custom:456" to null))
        assertTrue(view.matches(task))
        assertFalse(view.matches(task.copy(fields = task.fields - "custom:456")))
        assertFalse(view.copy(fieldSelections = mapOf("custom:123" to "low")).matches(task))
        val legacy = AsanaFields.restore(SavedView("", providerFilters = mapOf("custom_fields.123.value" to "high", "is_blocked" to "true")))
        assertEquals(mapOf("custom:123" to "high"), legacy.fieldSelections)
        assertEquals(mapOf("is_blocked" to "true"), legacy.providerFilters)
        assertFalse(legacy.matches(task))
    }
}
