package com.darkmatter.ilmok

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import com.darkmatter.ilmok.application.*
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WorkspaceScreensTest {
    private fun label(resource: StringResource) = runBlocking { getString(resource) }

    @Test fun confirmedTrioRunsWithDisplayedSnapshotAndRoles() = runComposeUiTest {
        val actions = FixtureActions()
        val sample = sampleDesk()
        val issue = sample.inbox.first()
        setContent { IlmokApp(sample, actions) }
        onNodeWithText(issue.title).performClick()
        onNodeWithText(label(Res.string.review_start)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.review_trio)).performScrollTo().performClick()
        onNodeWithText("b".repeat(40)).performScrollTo().assertExists()
        onNodeWithText(label(Res.string.review_run)).performClick()
        runOnIdle {
            assertEquals("prepared-id", actions.submitted?.requestId)
            assertEquals("confirmed body", actions.submitted?.input?.body)
            assertEquals("b".repeat(40), actions.submitted?.commitSha)
            assertEquals(ReviewAgent.entries.toSet(), actions.submittedRoles.keys)
            assertTrue(actions.submittedRoles.values.all { it.isNotBlank() })
        }
    }

    @Test fun inboxFiltersApplyAndResetInTheSample() = runComposeUiTest {
        val sample = sampleDesk()
        setContent { IlmokApp(sample) }
        onNodeWithText(label(Res.string.inbox_filters)).performClick()
        onNodeWithText(label(Res.string.no_deadline)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.apply_filters)).performClick()
        onNodeWithText(label(Res.string.no_matches)).assertExists()
        onNodeWithText(label(Res.string.filters_active)).performClick()
        onNodeWithText(label(Res.string.reset_filters)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.apply_filters)).performClick()
        onNodeWithText(sample.inbox.first().title).assertExists()
    }

    @Test fun selectCustomFieldByNameAndFilterOffline() = runComposeUiTest {
        val sample = sampleDesk()
        setContent { IlmokApp(sample) }
        onNodeWithText(label(Res.string.inbox_filters)).performClick()
        onNodeWithText(label(Res.string.add_filter)).performScrollTo().performClick()
        onNodeWithText("우선순위").performClick()
        onNodeWithText("높음").performClick()
        onNodeWithText(label(Res.string.apply_filters)).performClick()
        onNodeWithText(sample.inbox[1].title).assertExists()
        onNodeWithText(sample.inbox[2].title).assertDoesNotExist()
    }

    @Test fun reportSelectionReadsTheIssueAndRetriesItsSummary() = runComposeUiTest {
        val actions = FixtureActions()
        val desk = sampleDesk()
        val issue = desk.inbox.first()
        val run = SummaryRun(1, "Claude Code", "fixture prompt", "failed", "fixture error", 1, 2)
        val report = Report(issue, 1, false, listOf("QA"), listOf(run))
        setContent { IlmokApp(desk.copy(reports = listOf(report)), actions) }
        onNodeWithText(label(Res.string.reports)).performClick()
        onNodeWithText(issue.title).performClick()
        onNodeWithText("fixture error").assertExists()
        onNodeWithText(label(Res.string.retry_summary)).performScrollTo().performClick()
        runOnIdle {
            assertEquals(issue.id, actions.readId)
            assertEquals(issue.id to run.prompt, actions.summary)
        }
    }

    @Test fun settingsCanSelectAnIndividualSectionAndSaveTheProject() = runComposeUiTest {
        val actions = FixtureActions()
        setContent { IlmokApp(sampleDesk().copy(projects = emptyList()), actions) }
        onNodeWithText(label(Res.string.settings)).performClick()
        onNodeWithText(label(Res.string.add_project)).performClick()
        onNodeWithText("Fixture workspace").performClick()
        onNodeWithText("Fixture project").performClick()
        onNodeWithText(label(Res.string.future_sections)).performClick()
        onNodeWithText("Fixture section").performClick()
        onNodeWithText(label(Res.string.report_only)).performClick()
        onNodeWithText(label(Res.string.save_tracking)).performScrollTo().performClick()
        runOnIdle {
            val saved = assertNotNull(actions.saved)
            assertEquals("project", saved.project.id)
            assertEquals(WorkspaceKey.asana("workspace"), saved.workspace?.key)
            assertEquals(setOf("section"), saved.sections)
            assertFalse(saved.popup)
        }
    }

    @Test fun settingsChecksAgentOnRegistrationAndEveryVisit() = runComposeUiTest {
        var stored: AgentConnection? = null
        val checked = mutableListOf<ReviewAgent>()
        val connections = object : AgentConnections {
            override suspend fun configured() = listOfNotNull(stored)
            override suspend fun save(connection: AgentConnection): AgentConnection {
                stored = connection
                return connection
            }
            override suspend fun check(agent: ReviewAgent): AgentConnectionStatus {
                checked += agent
                return if (checked.size == 1) AgentConnectionStatus.SignInRequired else AgentConnectionStatus.SignedIn
            }
        }
        setContent { IlmokApp(sampleDesk().copy(projects = emptyList()), FixtureActions(connections)) }
        onNodeWithText(label(Res.string.settings)).performClick()
        onNodeWithText(label(Res.string.agent_add)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.save)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.agent_automatic_path)).performScrollTo().assertIsDisplayed()
        onNodeWithText(label(Res.string.agent_check_sign_in_required)).performScrollTo().assertIsDisplayed()

        onNodeWithText(label(Res.string.inbox)).performClick()
        onNodeWithText(label(Res.string.settings)).performClick()
        onNodeWithText(label(Res.string.agent_check_signed_in)).performScrollTo().assertIsDisplayed()
        onNodeWithText(label(Res.string.agent_check)).performScrollTo().performClick()
        runOnIdle {
            assertEquals(AgentConnection(ReviewAgent.CLAUDE), stored)
            assertEquals(List(3) { ReviewAgent.CLAUDE }, checked)
        }
    }

    @Test fun chatFoldersKeepSessionsSeparateAndAllowRetryWithoutAsana() = runComposeUiTest {
        val agents = ReviewAgent.entries
        val connections = object : AgentConnections {
            override suspend fun configured() = agents.map { AgentConnection(it) }
            override suspend fun save(connection: AgentConnection) = error("Unexpected change")
            override suspend fun check(agent: ReviewAgent) = error("Unexpected check")
        }
        val library = FixtureChatLibrary()
        setContent { IlmokApp(Desk(), FixtureActions(connections, library)) }
        onNodeWithText(label(Res.string.agent_chat)).performClick()
        onNodeWithText(label(Res.string.agent_chat_new_folder)).performClick()
        onNode(hasSetTextAction() and hasText(label(Res.string.agent_chat_folder_name))).performTextInput("Android planning")
        onNodeWithText(label(Res.string.save)).performClick()
        onNodeWithText(label(Res.string.agent_chat_new)).performClick()
        onNode(hasSetTextAction() and hasText(label(Res.string.agent_chat_session_name))).performTextInput("Research")
        onNodeWithText(label(Res.string.save)).performClick()
        onNodeWithText(label(Res.string.review_agent_codex)).performClick()
        onNode(hasSetTextAction()).performTextInput("First question")
        onNodeWithText(label(Res.string.agent_chat_send)).performClick()
        onNodeWithText("CLAUDE: First question").assertExists()
        onNodeWithText(label(Res.string.agent_chat_interrupted)).assertExists()

        onNodeWithText(label(Res.string.agent_chat_new)).performClick()
        onNode(hasSetTextAction() and hasText(label(Res.string.agent_chat_session_name))).performTextInput("Implementation")
        onNodeWithText(label(Res.string.save)).performClick()
        onNodeWithText("First question").assertDoesNotExist()
        onNodeWithText("Research").performClick()
        onNodeWithText(label(Res.string.agent_chat_retry)).performScrollTo().performClick()
        onNodeWithText("CODEX: First question").assertExists()
        onNodeWithText("CLAUDE: First question").assertExists()
        runOnIdle {
            assertEquals("Android planning", library.folderRows.value.single().name)
            assertEquals(listOf("Research", "Implementation"), library.sessionRows.value.map { it.title })
            assertEquals("turn" to ReviewAgent.CODEX, library.retry)
        }
    }

    private class FixtureChatLibrary : AgentChatLibrary {
        val folderRows = MutableStateFlow(emptyList<AgentChatFolder>())
        val sessionRows = MutableStateFlow(emptyList<AgentChatSession>())
        private val transcripts = MutableStateFlow(emptyMap<String, List<AgentChatTurn>>())
        var retry: Pair<String, ReviewAgent>? = null

        override fun folders() = folderRows
        override fun sessions(folderId: String) = sessionRows.map { rows -> rows.filter { it.folderId == folderId } }
        override fun turns(sessionId: String) = transcripts.map { it[sessionId].orEmpty() }

        override suspend fun createFolder(name: String) = AgentChatFolder("folder", name).also { folderRows.value += it }
        override suspend fun createSession(folderId: String, title: String) =
            AgentChatSession("${sessionRows.value.size}", folderId, title).also { sessionRows.value += it }

        override suspend fun renameFolder(folderId: String, name: String) = error("Unexpected rename")
        override suspend fun renameSession(sessionId: String, title: String) = error("Unexpected rename")

        override suspend fun send(sessionId: String, agents: List<ReviewAgent>, question: String) {
            val replies = agents.associateWith { agent ->
                if (agent == ReviewAgent.CODEX) AgentChatReply.Error(Failure.ReviewInterrupted)
                else AgentChatReply.Answer("${agent.name}: $question")
            }
            transcripts.value = mapOf(sessionId to listOf(AgentChatTurn("turn", question, replies)))
        }

        override suspend fun retry(turnId: String, agent: ReviewAgent) {
            retry = turnId to agent
            transcripts.value = transcripts.value.mapValues { (_, turns) ->
                turns.map { turn ->
                    if (turn.id == turnId) turn.copy(replies = turn.replies + (agent to AgentChatReply.Answer("${agent.name}: ${turn.question}")))
                    else turn
                }
            }
        }
    }

    private class FixtureActions(
        override val agentConnections: AgentConnections? = null,
        override val agentChat: AgentChatLibrary? = null,
    ) : DeskActions {
        var submitted: ReviewPreview? = null
        var submittedRoles: Map<ReviewAgent, String> = emptyMap()
        override suspend fun prepareReview(issueId: String, project: ReviewProjectKey, repositoryId: String) =
            ReviewPreview("prepared-id", issueId, project, LocalRepository(repositoryId, "checkout", "~/sample/checkout"),
                "b".repeat(40), ReviewIssueInput("QA", "confirmed body"), fileCount = 1)
        override suspend fun runReview(preview: ReviewPreview, instructions: String, roles: Map<ReviewAgent, String>) {
            submitted = preview
            submittedRoles = roles
        }
        var readId: String? = null
        var summary: Pair<String, String>? = null
        var saved: TrackingRule? = null
        override suspend fun read(id: String) { readId = id }
        override suspend fun summarize(id: String, prompt: String) { summary = id to prompt }
        override suspend fun detail(id: String) = "Fixture description"
        override suspend fun workspaces() = listOf(Ref("workspace", "Fixture workspace"))
        override suspend fun projects(workspace: String) = listOf(Ref("project", "Fixture project"))
        override suspend fun sections(project: String) = listOf(Ref("section", "Fixture section"))
        override suspend fun save(rule: TrackingRule, sections: List<Ref>) { saved = rule }
        override suspend fun connect(token: String) = error("Unexpected connection")
        override suspend fun disable(project: String) = error("Unexpected project removal")
        override suspend fun select(name: String, workspace: WorkspaceKey) = error("Unexpected view selection")
        override suspend fun saveView(view: SavedView, workspace: WorkspaceKey) = error("Unexpected view change")
        override suspend fun selectWorkspace(workspace: WorkspaceKey) = error("Unexpected workspace change")
        override suspend fun sync() = error("Unexpected sync")
    }
}
