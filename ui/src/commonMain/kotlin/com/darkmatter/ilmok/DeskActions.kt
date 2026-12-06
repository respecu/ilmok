package com.darkmatter.ilmok

import com.darkmatter.ilmok.domain.*

interface DeskActions {
    suspend fun connect(token: String)
    suspend fun workspaces(): List<Ref>
    suspend fun projects(workspace: String): List<Ref>
    suspend fun sections(project: String): List<Ref>
    suspend fun save(rule: TrackingRule, sections: List<Ref>)
    suspend fun disable(project: String)
    suspend fun sync()
    suspend fun select(name: String)
    suspend fun saveView(view: SavedView)
    suspend fun read(id: String)
    suspend fun detail(id: String): String
    suspend fun summarize(id: String, prompt: String)
}

internal fun sampleDesk(): Desk {
    val qa = Ref("qa", "검수 요청")
    val app = Ref("mobile", "모바일 앱")
    val web = Ref("web", "웹 서비스")
    val titles = listOf("결제 완료 화면의 영수증 버튼 확인", "회원 가입 시 이메일 안내 문구", "검색 결과의 날짜 정렬 확인",
        "알림 설정 변경 후 상태 확인", "장바구니 수량 변경 검수", "모바일 화면에서 결제 재시도", "프로필 사진 교체 확인", "주문 내역 필터 검수")
    return Desk(Ref("sample", "샘플 사용자"), listOf(web, app).map { Tracked(TrackingRule("sample", it), listOf(qa), null, null) },
        titles.mapIndexed { i, title -> Issue("sample-$i", title, "sample", false, mapOf((if (i < 5) web else app).id to qa), due = "2026-12-09") },
        views = listOf(SavedView("웹 QA", mapOf(web.id to setOf(qa.id))), SavedView("앱 QA", mapOf(app.id to null))))
}
