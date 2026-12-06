package com.darkmatter.ilmok

import com.darkmatter.ilmok.domain.*
import kotlin.test.*

class SharedCommonTest {
    @Test fun sampleInboxSavedViewsAndKoreanSearch() {
        val desk = sampleDesk()
        assertEquals(8, desk.inbox.size)
        val web = desk.views.first()
        val app = desk.views.last()
        assertEquals(5, desk.inbox.count(web::matches))
        assertEquals(3, desk.inbox.count(app::matches))
        assertEquals("모바일 화면에서 결제 재시도", desk.inbox.filter(app::matches).single { "결제" in it.title }.title)
    }

    @Test fun completedFilterAndProjectSectionsAreIndependent() {
        val view = SavedView("완료 QA", mapOf("a" to setOf("qa"), "b" to setOf("review")), true)
        val issue = Issue("x", "QA", "me", true, mapOf("a" to Ref("review", "검토")))
        assertFalse(view.matches(issue))
        assertTrue(view.matches(issue.copy(memberships = mapOf("b" to Ref("review", "검토")))))
        assertFalse(view.matches(issue.copy(completed = false)))
    }
}
