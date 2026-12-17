package ai.hermes.bridge.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import ai.hermes.bridge.ui.components.ApprovalCard
import ai.hermes.bridge.ui.components.AssistantBubble
import ai.hermes.bridge.ui.components.Composer
import ai.hermes.bridge.ui.components.ShapeFace
import ai.hermes.bridge.ui.components.SystemNote
import ai.hermes.bridge.ui.components.TaskCard
import ai.hermes.bridge.ui.components.ToolStep
import ai.hermes.bridge.ui.components.UserBubble
import ai.hermes.bridge.ui.sample.SampleData
import ai.hermes.bridge.ui.theme.HermesColor
import ai.hermes.bridge.ui.theme.HermesTheme
import ai.hermes.bridge.ui.theme.HermesType

/** One row in the thread — mirrors contracts/ui-models.json `message` kinds. */
sealed class ChatMessage(val id: String) {
    class User(id: String, val text: String) : ChatMessage(id)
    class Assistant(id: String, val text: String) : ChatMessage(id)
    class Task(id: String, val steps: List<ToolStep>, val durationLabel: String, val status: String) : ChatMessage(id)
    class Approval(id: String, val title: String, val detail: String, val command: String) : ChatMessage(id)
    class Note(id: String, val text: String) : ChatMessage(id)
}

data class ChatHeaderState(val name: String, val shape: String, val color: Color, val liveStatus: String, val busy:Boolean=false)

/**
 * SCREEN_SPECS.md §3. Help ("Hermes phone tools: …") intentionally has NO
 * inline-history composable here — it now only lives behind `onOpenToolsHelp`,
 * which the integrator should route to a bottom sheet (see ToolsHelpSheet
 * below), per "Help lives in overflow → bottom sheet, never inline in history."
 */
@Composable
fun ChatScreen(
    header: ChatHeaderState,
    messages: List<ChatMessage>,
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: (String) -> Unit,
    onAttach: () -> Unit,
    onMicToggle: () -> Unit,
    onApprove: (String) -> Unit,
    onDeny: (String) -> Unit,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onRename: () -> Unit,
    onClear: () -> Unit,
    onToggleVoice: () -> Unit,
    onOpenToolsHelp: () -> Unit,
    onCall: () -> Unit = {},
    onStudio: () -> Unit = {},
    onTalk: () -> Unit = {},
    talking: Boolean = false,
    sessionThread: String? = null,
    onApproveSession: (String) -> Unit = onApprove,
    controls: @Composable () -> Unit = {},
) {
    Scaffold(containerColor = HermesColor.bg, contentWindowInsets = WindowInsets.safeDrawing) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            ChatHeader(header, onBack, onOpenProfile, onRename, onClear, onToggleVoice, onOpenToolsHelp, onCall, onStudio, onTalk, talking, sessionThread)
            controls()
            val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
            androidx.compose.runtime.LaunchedEffect(messages.lastOrNull()?.id) {
                if (messages.isNotEmpty()) scroll.scrollToItem(messages.lastIndex)
            }
            LazyColumn(state = scroll,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(messages, key = { it.id }) { msg ->
                    when (msg) {
                        is ChatMessage.User -> UserBubble(msg.text)
                        is ChatMessage.Assistant -> AssistantBubble(msg.text)
                        is ChatMessage.Task -> TaskCard(steps = msg.steps, durationLabel = msg.durationLabel, status = msg.status)
                        is ChatMessage.Approval -> ApprovalCard(
                            title = msg.title, detail = msg.detail, command = msg.command,
                            onDeny = { onDeny(msg.id) }, onAllow = { onApprove(msg.id) },
                            onSession=if (sessionThread!=null && ai.hermes.bridge.ActionGate.canGroup(msg.id.removePrefix("a-")))
                                ({ onApproveSession(msg.id) }) else null,
                        )
                        is ChatMessage.Note -> SystemNote(msg.text)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(16.dp)) {
                Composer(value = draft, onValueChange = onDraftChange, onAttach = onAttach, onMicToggle = onMicToggle, onSend = { onSend(draft) })
            }
        }
    }
}

@Composable
private fun ChatHeader(
    header: ChatHeaderState,
    onBack: () -> Unit,
    onOpenProfile: () -> Unit,
    onRename: () -> Unit,
    onClear: () -> Unit,
    onToggleVoice: () -> Unit,
    onOpenToolsHelp: () -> Unit,
    onCall: () -> Unit,
    onStudio: () -> Unit,
    onTalk: () -> Unit,
    talking: Boolean,
    sessionThread: String?,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "Back" }) {
            Icon(Icons.Filled.ArrowBack, contentDescription = null, tint = HermesColor.ink)
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onOpenProfile)
                .semantics { contentDescription = "${header.name}, open bot profile" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShapeFace(shape = header.shape, color = header.color, size = 32.dp)
            Spacer(Modifier.width(10.dp))
            Column {
                Text(header.name, maxLines=1, overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis, style = HermesType.bodyMedium, color = HermesColor.ink)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    if(header.busy) {
                        androidx.compose.material3.CircularProgressIndicator(Modifier.size(11.dp),color=HermesColor.warm,strokeWidth=1.5.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(header.liveStatus, maxLines=1, overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        style=HermesType.caption, color=if(header.busy) HermesColor.warm else HermesColor.mute)
                }
            }
        }
        IconButton(onClick = onCall) {
            Icon(Icons.Filled.Call, contentDescription = "Call assistant", tint = HermesColor.ink)
        }
        Box {
            IconButton(onClick = { menuOpen = true }, modifier = Modifier.semantics { contentDescription = "More options" }) {
                Icon(Icons.Filled.MoreVert, contentDescription = null, tint = HermesColor.mute)
            }
            androidx.compose.material3.DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                val gate = ai.hermes.bridge.ActionGate
                androidx.compose.material3.DropdownMenuItem(text = { Text("Studio") }, onClick = { menuOpen=false; onStudio() })
                androidx.compose.material3.DropdownMenuItem(text = { Text(if(talking) "End voice" else "Talk in chat") }, onClick = {menuOpen=false; onTalk()})
                if (sessionThread!=null) {
                    val approved=gate.sessionOn(sessionThread)
                    androidx.compose.material3.DropdownMenuItem(
                        text={ Column {
                            Text("Approve all")
                            Text("This chat · 15 min",style=HermesType.caption,color=HermesColor.mute)
                        } },
                        trailingIcon={androidx.compose.material3.Checkbox(approved,null)},
                        enabled=!gate.paused.value,
                        onClick={ gate.setSession(sessionThread,!approved); menuOpen=false }
                    )
                }
                if (gate.paused.value || ai.hermes.bridge.PhoneAgent.running) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text(if(gate.paused.value) "Resume" else "Pause") },
                        onClick = { menuOpen=false; gate.endSession(); gate.paused.value = !gate.paused.value })
                }
                if (ai.hermes.bridge.PhoneAgent.running || ai.hermes.bridge.BridgeRuntime.commandRunning || talking) {
                    androidx.compose.material3.DropdownMenuItem(text = { Text("Stop",color=HermesColor.error) },
                        onClick = { menuOpen=false; if(talking) onTalk(); gate.stop() })
                }
                androidx.compose.material3.DropdownMenuItem(text = { Text("Settings") }, onClick = { menuOpen = false; onOpenToolsHelp() })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; onRename() })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Toggle voice") }, onClick = { menuOpen = false; onToggleVoice() })
                androidx.compose.material3.DropdownMenuItem(text = { Text("Clear chat") }, onClick = { menuOpen = false; onClear() })
            }
        }
    }
}

/**
 * The "Hermes phone tools: …" help content, moved out of chat history into a
 * bottom sheet per SCREEN_SPECS.md ("Help lives in overflow → bottom sheet,
 * never inline in history"). Wrap with ModalBottomSheet upstream; this is just
 * the content.
 */
@Composable
fun ToolsHelpSheet(modifier: Modifier = Modifier) {
    Column(modifier.padding(20.dp)) {
        Text("Hermes phone tools", style = HermesType.title, color = HermesColor.ink)
        Spacer(Modifier.height(12.dp))
        listOf(
            "open <app>" to "launch",
            "open <app>, search <name>, and call" to "full call flow",
            "open <app>, search <name>, and write \"text\"" to "send message",
            "Telegram draft \u00B7 battery \u00B7 current app \u00B7 notifications" to null,
            "scroll \u00B7 tap text \u00B7 type text \u00B7 back/home \u00B7 press enter" to null,
            "send sms to <number> saying <text>" to null,
        ).forEach { (cmd, desc) ->
            Row(Modifier.padding(vertical = 6.dp)) {
                Text("\u2022 ", style = HermesType.body, color = HermesColor.accent)
                Column {
                    Text(cmd, style = HermesType.mono, color = HermesColor.ink)
                    desc?.let { Text(it, style = HermesType.caption, color = HermesColor.mute) }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Chat me kuch bhi natural likho \u2014 main parse karke chalata hoon.",
            style = HermesType.caption, color = HermesColor.dim,
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF06070A)
@Composable
private fun ChatScreenPreview() {
    var draft by remember { mutableStateOf("") }
    HermesTheme {
        ChatScreen(
            header = ChatHeaderState("Hi", "drop", HermesColor.accent, "Online"),
            messages = listOf(
                ChatMessage.User("m1", SampleData.userCommand),
                ChatMessage.Task("t1", SampleData.taskSteps, "3.2s", "error"),
                ChatMessage.Assistant("m2", SampleData.assistantReply),
            ),
            draft = draft, onDraftChange = { draft = it }, onSend = {}, onAttach = {}, onMicToggle = {},
            onApprove = {}, onDeny = {}, onBack = {}, onOpenProfile = {},
            onRename = {}, onClear = {}, onToggleVoice = {}, onOpenToolsHelp = {},
        )
    }
}
