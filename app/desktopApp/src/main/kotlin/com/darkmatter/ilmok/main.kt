package com.darkmatter.ilmok

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import com.darkmatter.ilmok.agents.ClaudeRunner
import com.darkmatter.ilmok.agents.DesktopAgentConnections
import com.darkmatter.ilmok.agents.DesktopReviewAgentRunner
import com.darkmatter.ilmok.domain.ReviewAgent
import com.darkmatter.ilmok.application.*
import ilmok.ui.generated.resources.*
import org.jetbrains.compose.resources.*
import com.darkmatter.ilmok.platform.*
import com.darkmatter.ilmok.storage.*
import kotlinx.coroutines.*
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val clockFormat = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.systemDefault())
private fun stamp(ms: Long): String = clockFormat.format(Instant.ofEpochMilli(ms))

fun main() {
    val dir = Path.of(System.getProperty("user.home"), ".ilmok")
    val instance = SingleInstance.acquire(dir) ?: return
    instance.use {
        val labels = runBlocking { trayLabels() }
        application {
            var visible by remember { mutableStateOf(true) }
            var focus by remember { mutableIntStateOf(0) }
            var report by remember { mutableStateOf<String?>(null) }
            val scope = rememberCoroutineScope()
            var manual by remember { mutableStateOf<() -> Unit>({}) }
            fun show(id: String?) { report = id; visible = true; focus++ }
            val tray = remember { DesktopTray(labels, ::show, { manual() }, ::exitApplication) }
            val model = remember {
                val connections = DesktopAgentConnections(dir.resolve("agents.properties"))
                val textRunner = DesktopReviewAgentRunner(command = connections::command)
                DesktopDesk(
                    IlmokDatabase.open(dir.resolve("ilmok.db")),
                    ClaudeRunner(command = { connections.command(ReviewAgent.CLAUDE) }),
                    developmentToken = System.getenv("ILMOK_ASANA_TOKEN"),
                    reviewRunner = textRunner,
                    agentConnections = connections,
                    chatRunner = textRunner,
                ) { r, origin ->
                    tray.notify(r.issue, r.title, listOfNotNull(origin, r.due?.let { due -> getString(Res.string.due, due) }).joinToString(" · "))
                }
            }
            val desk by model.desk.collectAsState()
            val status by model.status.collectAsState()
            DisposableEffect(Unit) {
                tray.install()
                manual = { scope.launch { try { model.sync() } catch (e: Exception) { model.status.value = e as? AppFailure ?: AppFailure(Failure.Operation) } } }
                onDispose { model.close(); tray.close() }
            }
            LaunchedEffect(desk.projects) { desk.projects.mapNotNull { it.lastSuccess }.maxOrNull()?.let { tray.lastSuccess(getString(Res.string.last_success, stamp(it))) } }
            LaunchedEffect(Unit) {
                while (isActive) {
                    if (withContext(Dispatchers.IO) { instance.requested() }) show(null)
                    delay(600)
                }
            }
            Window(onCloseRequest = { if (tray.available) visible = false else exitApplication() }, visible = visible,
                state = rememberWindowState(width = 1120.dp, height = 760.dp), title = stringResource(Res.string.window_title)) {
                LaunchedEffect(focus) {
                    if (visible && focus > 0) { window.extendedState = java.awt.Frame.NORMAL; window.toFront(); window.requestFocus() }
                }
                val banner = status?.let { statusMessage(it) } ?: if (desk.projects.any { it.error != null })
                    stringResource(Res.string.sync_offline) else ""
                IlmokApp(desk, model, banner, ::stamp, report, navigationReset = focus) { report = null }
            }
        }
    }
}
