package ai.hermes.bridge.ui.sample

import androidx.compose.ui.graphics.Color
import ai.hermes.bridge.ui.components.ThreadRow
import ai.hermes.bridge.ui.components.ToolStep
import ai.hermes.bridge.ui.theme.HermesColor

/** Sample data for @Preview only — shapes mirror contracts/ui-models.json exactly. Not shipped to prod. */
object SampleData {

    val threads = listOf(
        ThreadRow(
            id = "relay", title = "Hermes", shape = "drop", color = HermesColor.accent,
            preview = "Call tap ho gaya (deep roommate), lekin ringing confirm nahi hua.",
            updated = "1m", unread = 0, liveState = "running", liveTool = "find_nodes",
        ),
        ThreadRow(
            id = "b-29ac41", title = "Night owl", shape = "bubble", color = Color(0xFF2EA8FF),
            preview = "Reminder set for 11:30pm.", updated = "2h", unread = 2, liveState = "idle",
        ),
        ThreadRow(
            id = "b-77cd02", title = "Errand bot", shape = "shield", color = Color(0xFF5BE04A),
            preview = "Could not reach the pharmacy number.", updated = "Yesterday", unread = 0, liveState = "error",
        ),
    )

    val taskSteps = listOf(
        ToolStep("step-1", "open_app", "Opened WhatsApp", "done"),
        ToolStep("step-2", "find_nodes", "Found contact \u201cdeep roommate\u201d", "done"),
        ToolStep("step-3", "tap_node", "Tapped voice-call icon", "done"),
        ToolStep("step-4", "observe", "Ringing state not confirmed on screen", "error", "Screenshot showed no call UI yet"),
    )

    const val assistantReply =
        "Call tap ho gaya (deep roommate), lekin ringing confirm nahi hua. Phone pe check kar."

    const val userCommand = "Open WhatsApp and search deep roommate and call him voice call"

    val approval = Triple(
        "Allow git push?",
        "Hermes wants to run a shell command",
        "git push origin v2.4",
    )
}
