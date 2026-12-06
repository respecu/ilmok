package com.darkmatter.ilmok

import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import com.darkmatter.ilmok.domain.*
import ilmok.ui.generated.resources.*
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WorkspaceScreensTest {
    private fun label(resource: StringResource) = runBlocking { getString(resource) }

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
            assertEquals(setOf("section"), saved.sections)
            assertFalse(saved.popup)
        }
    }

    private class FixtureActions : DeskActions {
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
        override suspend fun select(name: String) = error("Unexpected view selection")
        override suspend fun saveView(view: SavedView) = error("Unexpected view change")
        override suspend fun sync() = error("Unexpected sync")
    }
}
