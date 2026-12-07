package com.darkmatter.ilmok

import com.darkmatter.ilmok.domain.*
import com.darkmatter.ilmok.asana.AsanaFields
import com.darkmatter.ilmok.application.AgentChatLibrary
import com.darkmatter.ilmok.application.AppFailure
import com.darkmatter.ilmok.application.Failure

interface ReviewActions {
    suspend fun attachReviewRepository(project: ReviewProjectKey): Unit = throw AppFailure(Failure.ReviewUnavailable)
    suspend fun detachReviewRepository(project: ReviewProjectKey, repositoryId: String): Unit =
        throw AppFailure(Failure.ReviewUnavailable)
    suspend fun saveReviewProject(settings: ProjectReviewSettings): Unit = throw AppFailure(Failure.ReviewUnavailable)
    suspend fun prepareReview(issueId: String, project: ReviewProjectKey, repositoryId: String): ReviewPreview =
        throw AppFailure(Failure.ReviewUnavailable)
    suspend fun runReview(preview: ReviewPreview, instructions: String, roles: Map<ReviewAgent, String>): Unit =
        throw AppFailure(Failure.ReviewUnavailable)
    suspend fun retryReview(requestId: String, agent: ReviewAgent, expectedAttempt: Int): Unit =
        throw AppFailure(Failure.ReviewUnavailable)
}

interface DeskActions : ReviewActions {
    val agentConnections: AgentConnections? get() = null
    val agentChat: AgentChatLibrary? get() = null

    suspend fun connect(token: String)
    suspend fun workspaces(): List<Ref>
    suspend fun projects(workspace: String): List<Ref>
    suspend fun sections(project: String): List<Ref>
    suspend fun save(rule: TrackingRule, sections: List<Ref>)
    suspend fun disable(project: String)
    suspend fun sync()
    suspend fun select(name: String, workspace: WorkspaceKey = WorkspaceKey.allAsana)
    suspend fun saveView(view: SavedView, workspace: WorkspaceKey = WorkspaceKey.allAsana)
    suspend fun selectWorkspace(workspace: WorkspaceKey)
    suspend fun read(id: String)
    suspend fun detail(id: String): String
    suspend fun summarize(id: String, prompt: String)
}

internal fun sampleDesk(sampleResult: String = "QA fixture result"): Desk {
    val qa = Ref("qa", "검수 요청")
    val app = Ref("mobile", "모바일 앱")
    val web = Ref("web", "웹 서비스")
    val titles = listOf("결제 완료 화면의 영수증 버튼 확인", "회원 가입 시 이메일 안내 문구", "검색 결과의 날짜 정렬 확인",
        "알림 설정 변경 후 상태 확인", "장바구니 수량 변경 검수", "모바일 화면에서 결제 재시도", "프로필 사진 교체 확인", "주문 내역 필터 검수")
    val workspace = Workspace(WorkspaceKey.asana("studio"), "디자인 스튜디오")
    val repo = LocalRepository("sample-repo", "checkout", "~/sample/checkout")
    val reviewProject = ReviewProjectKey("sample", workspace.key, web.id)
    val settings = ProjectReviewSettings(reviewProject, true, listOf(repo), repo.id)
    val sampleRequest = ReviewRequest("sample-review", reviewProject, "sample-0", repo, "abc1234".padEnd(40, '0'),
        ReviewIssueInput(titles.first(), "결제 후 영수증 링크를 확인합니다."), "재현 조건과 테스트를 정리해 주세요.", 1_795_478_400_000L)
    val review = ReviewHistory(sampleRequest, listOf(ReviewAttempt(sampleRequest.id, ReviewAgent.CLAUDE, "",
        1, ReviewState.SUCCEEDED, result = sampleResult)))
    return Desk(Ref("sample", "샘플 사용자"), listOf(web, app).map { project ->
        Tracked(TrackingRule("sample", project, workspace = workspace), listOf(qa), lastSuccess = 1_795_478_400_000L,
            error = null, review = settings.takeIf { project == web })
    },
        titles.mapIndexed { i, title -> Issue("sample-$i", title, "sample", false, mapOf((if (i < 5) web else app).id to qa), due = "2026-12-09",
            fields = mapOf(
                AsanaFields.tags to IssueField("", mapOf("qa" to "QA")),
                AsanaFields.custom("priority") to IssueField("우선순위", if (i < 2) mapOf("high" to "높음") else mapOf("normal" to "보통")),
            )) },
        views = listOf(SavedView("웹 QA", mapOf(web.id to setOf(qa.id))), SavedView("앱 QA", mapOf(app.id to null))),
        reviewHistory = mapOf(sampleRequest.issueId to listOf(review)))
}
