package com.myrgic.stage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.myrgic.stage.OpenRoom
import com.myrgic.stage.OpenRun
import com.myrgic.stage.RunsState
import com.myrgic.stage.core.Card
import com.myrgic.stage.core.Line
import com.myrgic.stage.core.Run

private enum class Tab(val label: String) { Talk("Talk"), Board("Board"), Runs("Runs") }

@Composable
fun RoomScreen(open: OpenRoom, on: StageActions) {
    var tab by rememberSaveable(open.room.id) { mutableStateOf(Tab.Talk) }
    Column(Modifier.fillMaxSize().imePadding()) {
        TopBar(open.room.title, status(open), on.closeRoom)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Tab.entries.forEach { t ->
                Box(
                    Modifier.heightIn(min = 48.dp).selectable(t == tab, role = Role.Tab) { tab = t }.padding(horizontal = 12.dp),
                    Alignment.Center,
                ) { Eyebrow(t.label, color = if (t == tab) Tokens.accent else Tokens.fg3) }
            }
        }
        HorizontalDivider(color = Tokens.border)
        open.content.problem?.let { Notice(it.message.orEmpty() + if (open.content.loaded) " Showing what was read before." else "") }
        if (open.content.gaps) Notice("The room's record is damaged. Some lines are missing here.")
        when (tab) {
            Tab.Talk -> Talk(open, on)
            Tab.Board -> Board(open.content.cards, open.content.loaded)
            Tab.Runs -> Runs(open.runs, on)
        }
    }
}

private fun status(open: OpenRoom): String = when {
    open.content.problem != null -> "Trying to reconnect"
    !open.content.loaded -> "Opening"
    open.content.activity.agentBusy -> "Cog is answering"
    open.content.activity.workersBusy -> "A run is working"
    else -> "Live"
}

@Composable
private fun TopBar(title: String, detail: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 24.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Link("←", back, Modifier.semantics { contentDescription = "Back" }, color = Tokens.fg)
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.semantics { heading() }, style = Type.h3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.small)
        }
    }
}

@Composable
private fun Talk(open: OpenRoom, on: StageActions) = Column(Modifier.fillMaxSize()) {
    val lines = open.content.lines
    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { list.firstVisibleItemIndex == 0 } }
    // The list runs bottom up, so item 0 is the newest line. A reader who scrolled back is left alone.
    LaunchedEffect(lines.lastOrNull()?.id) { if (list.firstVisibleItemIndex <= 1) list.scrollToItem(0) }

    Box(Modifier.weight(1f)) {
        LazyColumn(
            Modifier.fillMaxSize(), list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            reverseLayout = true, verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.Bottom),
        ) {
            items(lines.asReversed(), key = { it.id }) { LineView(it, on.expand) }
            if (open.content.older) item { Text("Earlier lines are on the Stage page.", style = Type.small) }
        }
        if (lines.isEmpty() && open.content.loaded) Empty("Nothing said yet", "The first line starts the room's record.")
        if (!atEnd) NewestButton(list, Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
    HorizontalDivider(color = Tokens.border)
    open.notice?.let { Notice(it, action = "Dismiss", onAction = on.dismissNotice) }
    Composer(open, on)
}

@Composable
private fun NewestButton(list: LazyListState, modifier: Modifier) {
    var go by remember { mutableStateOf(0) }
    LaunchedEffect(go) { if (go > 0) list.scrollToItem(0) }
    Box(modifier.background(Tokens.bgElevated, RoundedCornerShape(4.dp))) { Action("↓ Newest", { go++ }) }
}

@Composable
private fun LineView(line: Line, expand: (String) -> Unit) = Column(Modifier.fillMaxWidth()) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(line.speaker, Modifier.weight(1f, fill = false), style = Type.small, color = if (line.from == "cog") Tokens.accent else Tokens.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(ago(line.at), style = Type.small)
    }
    val failed = line.isTurnError
    SelectionContainer {
        Text(
            if (failed) "The turn failed: ${line.text.removePrefix("error: ")}" else line.text,
            Modifier.padding(top = 4.dp), style = Type.body,
            color = if (line.from == "sys" && !failed) Tokens.fg3 else Tokens.fg2,
        )
    }
    if (line.truncated) Link("Show the whole line", { expand(line.id) }, Modifier.offset(x = (-12).dp))
    line.files.forEach { Text("${it.name}${size(it.size)}", Modifier.padding(top = 6.dp), style = Type.small) }
}

private fun size(bytes: Long?) = when {
    bytes == null -> ""
    bytes < 1024 -> "  $bytes B"
    bytes < 1024 * 1024 -> "  ${bytes / 1024} KB"
    else -> "  ${bytes / (1024 * 1024)} MB"
}

@Composable
private fun Composer(open: OpenRoom, on: StageActions) = Column(Modifier.background(Tokens.bgCard).padding(horizontal = 24.dp, vertical = 12.dp)) {
    Field(open.draft, on.setDraft, "Say something in this room")
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(
            Modifier.heightIn(min = 48.dp).toggleable(open.wakeAgent, role = Role.Switch, onValueChange = on.setWakeAgent),
            Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
        ) {
            Text(if (open.wakeAgent) "●" else "○", style = Type.small, color = if (open.wakeAgent) Tokens.accent else Tokens.fg3)
            Text(if (open.wakeAgent) "Cog answers" else "No answer", style = Type.small)
        }
        Action(if (open.sending) "Sending…" else "Send", on.send, enabled = open.draft.isNotBlank() && !open.sending, primary = true)
    }
}

private val SECTIONS = listOf("questions" to "Questions", "tasks" to "Tasks", "decisions" to "Decisions", "pinned" to "Pinned")

@Composable
private fun Board(cards: List<Card>, loaded: Boolean) {
    if (cards.isEmpty()) {
        if (loaded) Empty("The board is empty", "Tasks, questions and decisions show here as the room records them.")
        return
    }
    val known = SECTIONS.map { it.first }
    val sections = SECTIONS + (cards.map { it.section }.distinct() - known.toSet()).map { it to it }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        sections.forEach { (id, label) ->
            val inIt = cards.filter { it.section == id }
            if (inIt.isEmpty()) return@forEach
            item(key = "section-$id") { Text(label, Modifier.padding(top = 8.dp).semantics { heading() }, style = Type.h3) }
            items(inIt, key = { it.id }) { card ->
                Column(Modifier.fillMaxWidth().background(Tokens.bgCard, RoundedCornerShape(8.dp)).border(1.dp, Tokens.border, RoundedCornerShape(8.dp)).padding(16.dp)) {
                    Text(card.text + if (card.truncated) "…" else "", style = Type.body)
                    card.state?.let { StateLabel(it, Modifier.padding(top = 10.dp)) }
                }
            }
        }
    }
}

/** Violet marks what is live, plain white what needs a look, grey the rest. */
@Composable
private fun StateLabel(state: String, modifier: Modifier = Modifier) = Text(
    state, modifier, style = Type.small,
    color = when (state) {
        "running" -> Tokens.accent
        "open", "blocked", "waiting", "stalled", "failed", "lost" -> Tokens.fg
        else -> Tokens.fg3
    },
)

@Composable
private fun Runs(state: RunsState, on: StageActions) {
    LaunchedEffect(Unit) { on.loadRuns() }
    Column(Modifier.fillMaxSize()) {
        state.problem?.let { Notice(it, action = "Try again", onAction = on.loadRuns) }
        LazyColumn(Modifier.fillMaxSize()) {
            items(state.runs, key = { it.id }) { run ->
                Column(Modifier.fillMaxWidth().clickable { on.openRun(run) }.padding(horizontal = 24.dp, vertical = 16.dp)) {
                    Text(run.title, style = Type.body, color = Tokens.fg, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.padding(top = 6.dp), Arrangement.spacedBy(16.dp)) {
                        StateLabel(run.state)
                        run.model?.let { Text(it, style = Type.small) }
                        Text(ago(run.endedAt ?: run.startedAt), style = Type.small)
                    }
                }
                HorizontalDivider(color = Tokens.border)
            }
            if (state.runs.isEmpty() && state.problem == null) item {
                if (state.loading) Text("Reading the runs", Modifier.padding(24.dp), style = Type.small)
                else Empty("No runs in this room", "A run shows here when a task is handed to a worker.")
            }
        }
    }
}

@Composable
fun RunScreen(open: OpenRun, on: StageActions) {
    var stopping by rememberSaveable(open.run.id) { mutableStateOf(false) }
    val run = open.run
    Column(Modifier.fillMaxSize()) {
        TopBar(run.title, listOfNotNull(run.state, run.model, ago(run.endedAt ?: run.startedAt)).joinToString("  ·  "), on.closeRun)
        HorizontalDivider(Modifier.padding(top = 12.dp), color = Tokens.border)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp)) {
            open.problem?.let { Notice(it, Modifier.padding(bottom = 16.dp)) }
            run.reason?.let { Text(it, Modifier.padding(bottom = 16.dp), style = Type.body, color = Tokens.fg) }
            val text = open.text
            if (text == null) {
                if (open.problem == null) Text("Reading the brief", style = Type.small)
            } else SelectionContainer {
                Column {
                    if (text.report != null) {
                        Text("Report", style = Type.h3)
                        Text(text.report.orEmpty(), Modifier.padding(top = 8.dp, bottom = 32.dp), style = Type.body)
                    }
                    Text("Task", style = Type.h3)
                    Text(text.brief, Modifier.padding(top = 8.dp), style = Type.body, color = Tokens.fg3)
                }
            }
        }
        // Only the seat that started a run may stop it.
        if (run.mine && run.state == "running") {
            HorizontalDivider(color = Tokens.border)
            Action("Stop this run", { stopping = true }, Modifier.padding(24.dp))
        }
    }
    if (stopping) AlertDialog(
        onDismissRequest = { stopping = false },
        title = { Text("Stop this run?", style = Type.h3) },
        text = { Text("The worker ends within about 20 seconds. What it has not finished is not picked up again.", style = Type.body) },
        confirmButton = { Link("Stop the run", { stopping = false; on.stopRun(run) }) },
        dismissButton = { Link("Let it work", { stopping = false }, color = Tokens.fg3) },
        containerColor = Tokens.bgElevated,
    )
}
