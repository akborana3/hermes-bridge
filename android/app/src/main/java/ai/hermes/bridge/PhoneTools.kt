package ai.hermes.bridge

import org.json.JSONArray
import org.json.JSONObject

/**
 * v10 DIRECT mode: OpenAI function-calling schemas for the on-device phone tools.
 * Every name maps 1:1 to a CommandDispatcher action (params shapes match the
 * existing modules exactly — see CommandDispatcher/ExtendedTools/BridgeAccessibilityService).
 * Destructive tools are gated behind a user approval card by PhoneAgent.
 */
object PhoneTools {

    /** Tools that need explicit user approval before dispatch. */
    val destructive: Set<String> = setOf("sms_send", "call", "file_delete", "file_put", "notify_reply", "notifications_action", "schedule_create", "schedule_delete", "schedule_run")

    fun isDestructive(name: String): Boolean = name in destructive

    private fun prop(type: String, desc: String): JSONObject =
        JSONObject().put("type", type).put("description", desc)

    private fun enumProp(values: List<String>, desc: String): JSONObject =
        prop("string", desc).put("enum", JSONArray(values))

    private fun obj(props: JSONObject, required: List<String> = emptyList()): JSONObject =
        JSONObject().put("type", "object").put("properties", props)
            .put("required", JSONArray(required))

    private fun fn(name: String, desc: String, parameters: JSONObject): JSONObject =
        JSONObject().put("type", "function").put(
            "function", JSONObject().put("name", name).put("description", desc).put("parameters", parameters)
        )

    /** The tools array for POST /chat/completions. */
    val schemas: JSONArray = JSONArray().apply {
        put(fn("terminal","Run one local read-only diagnostic with approval.",obj(JSONObject()
            .put("command",enumProp(DiagnosticShell.commands,"Exact command")),listOf("command"))))
        put(fn("agenda","Upcoming visible calendar events in local time. start is epoch milliseconds.",
            obj(JSONObject().put("hours",prop("integer","Next 1 to 48 hours, default 24")))))
        put(fn("map_search","Open a place search in Maps.",obj(JSONObject()
            .put("query",prop("string","Place name or address")),listOf("query"))))
        put(fn("calendar_draft","Open an event draft for the user to save.",obj(JSONObject()
            .put("title",prop("string","Event name")).put("start",prop("integer","Epoch milliseconds"))
            .put("minutes",prop("integer","Duration in minutes")),listOf("title","start"))))
        put(fn("whatsapp_message", "For a user-requested WhatsApp message, use this one task, without opening WhatsApp or searching the screen first. Hermes resolves the contact locally and reviews one draft.",
            obj(JSONObject().put("contact",prop("string","Exact saved contact name or international number"))
                .put("message",prop("string","Exact text to send")),listOf("contact","message"))))
        put(fn("call_contact", "Request a regular phone call to a saved contact or number. The phone resolves the contact and reviews the call locally.",
            obj(JSONObject().put("contact",prop("string","Saved contact name or number")),listOf("contact"))))
        put(fn("social_draft", "Prepare a text draft for the user to send from WhatsApp, Telegram or Instagram.",
            obj(JSONObject().put("app", enumProp(listOf("whatsapp","telegram","instagram"), "Destination"))
                .put("text", prop("string", "Draft")), listOf("app","text"))))
        put(fn("ai_call", "Ask user to start a paid AI voice call on their configured calling relay. E.164 numbers only.",
            obj(JSONObject().put("number", prop("string", "Destination"))
                .put("goal", prop("string", "Conversation goal")), listOf("number","goal"))))
        put(fn("observe",
            "Read the current screen: foreground app/activity plus visible UI nodes (id, text, desc, cls, bounds, clickable, editable). ALWAYS call this before acting so you know what is on screen.",
            obj(JSONObject())))
        put(fn("tap_node","Click one visible node from the latest observation. Use its exact id, and observe again after any change.",
            obj(JSONObject().put("node_id",prop("string","Latest node id")),listOf("node_id"))))
        put(fn("act",
            "Perform a UI gesture. type=tap needs x,y (screen pixels, from observe bounds); type=swipe needs x,y,x2,y2; type=text types into the focused editable field (tap the field first); back/home/recents are global navigation.",
            obj(JSONObject()
                .put("type", enumProp(listOf("tap", "swipe", "text", "back", "home", "recents"), "Gesture kind"))
                .put("x", prop("integer", "X coordinate in screen pixels (tap/swipe start)"))
                .put("y", prop("integer", "Y coordinate in screen pixels (tap/swipe start)"))
                .put("x2", prop("integer", "Swipe end X"))
                .put("y2", prop("integer", "Swipe end Y"))
                .put("text", prop("string", "Text to type (type=text only)")),
                listOf("type"))))
        put(fn("open_app",
            "Launch an app by package name (e.g. com.android.chrome). Aliases: chrome, youtube.",
            obj(JSONObject().put("pkg", prop("string", "Package name or alias")), listOf("pkg"))))
        put(fn("open_url",
            "Open a URL in the default browser.",
            obj(JSONObject().put("url", prop("string", "URL to open")), listOf("url"))))
        put(fn("tap_text",
            "Find a visible node whose text/content-description contains the given text and click it (or its clickable parent). Prefer this over coordinate taps when a label is known.",
            obj(JSONObject()
                .put("text", prop("string", "Text or content-description to match"))
                .put("exact", prop("boolean", "Require exact match instead of contains (default false)"))
                .put("clickable", prop("boolean", "Only match nodes with this clickable flag"))
                .put("cls", prop("string", "Only match nodes whose class name contains this")),
                listOf("text"))))
        put(fn("find_nodes",
            "Search the current screen for nodes matching text/content-description WITHOUT clicking anything. Returns matching nodes (id, text, desc, cls, bounds, clickable, editable). Use to verify state or locate a target before acting; cheaper than a full observe when you know the label.",
            obj(JSONObject()
                .put("text", prop("string", "Text or content-description to match (empty string matches all nodes)"))
                .put("exact", prop("boolean", "Require exact match instead of contains (default false)"))
                .put("clickable", prop("boolean", "Only match nodes with this clickable flag"))
                .put("cls", prop("string", "Only match nodes whose class name contains this")),
                listOf("text"))))
        put(fn("wait",
            "Wait until a node matching text/content-description appears on screen (polls every 200ms up to timeoutMs). Use after taps/navigation that trigger loading instead of guessing delays. Returns found, timed_out and the matching nodes.",
            obj(JSONObject()
                .put("text", prop("string", "Text or content-description to wait for"))
                .put("timeoutMs", prop("integer", "Max wait in milliseconds (0-25000, default 10000)"))
                .put("exact", prop("boolean", "Require exact match instead of contains (default false)"))
                .put("clickable", prop("boolean", "Only match nodes with this clickable flag"))
                .put("cls", prop("string", "Only match nodes whose class name contains this")),
                listOf("text"))))
        put(fn("screenshot",
            "Capture a screenshot of the current screen (requires screen-capture consent granted in app Settings). Use when the accessibility tree is insufficient (games, images, canvas).",
            obj(JSONObject())))
        put(fn("device_info",
            "Device model, Android version, battery, free storage and permission/accessibility status.",
            obj(JSONObject())))
        put(fn("current_app",
            "Package name and activity currently in the foreground.",
            obj(JSONObject())))
        put(fn("notifications",
            "List current notifications (app, title, text, actions).",
            obj(JSONObject())))
        put(fn("sms_send",
            "DESTRUCTIVE — send an SMS text message. Requires user approval. Confirm recipient and content with the user first.",
            obj(JSONObject()
                .put("to", prop("string", "Recipient phone number"))
                .put("body", prop("string", "Message text")),
                listOf("to", "body"))))
        put(fn("sms_list",
            "Read recent SMS messages (inbox).",
            obj(JSONObject().put("limit", prop("integer", "Max messages to return (1-200, default 50)")))))
        put(fn("call",
            "DESTRUCTIVE — place a phone call immediately. Requires user approval. Confirm the number with the user first.",
            obj(JSONObject().put("number", prop("string", "Phone number to call")), listOf("number"))))
        put(fn("call_log",
            "Read recent call history (number, type, date, duration).",
            obj(JSONObject().put("limit", prop("integer", "Max entries to return")))))
        put(fn("clipboard_read",
            "Read the current clipboard text (Android may block background reads).",
            obj(JSONObject())))
        put(fn("clipboard_write",
            "Copy text to the clipboard.",
            obj(JSONObject().put("text", prop("string", "Text to copy")), listOf("text"))))
        put(fn("volume",
            "Set volume on a chosen stream. Provide level (0 through reported max), or volume as an alias.",
            obj(JSONObject()
                .put("stream", enumProp(listOf("music", "ring", "alarm", "notification"), "Audio stream"))
                .put("level", prop("integer", "Absolute level from zero to stream maximum"))
                .put("volume", prop("integer", "Alias for level")), listOf("level"))))
        put(fn("media",
            "Control media playback via media keys.",
            obj(JSONObject().put("action", enumProp(listOf("play", "pause", "next", "previous", "prev", "stop"), "Playback action")),
                listOf("action"))))
        put(fn("alarm",
            "Set an alarm (24h clock).",
            obj(JSONObject()
                .put("hour", prop("integer", "Hour 0-23"))
                .put("minute", prop("integer", "Minute 0-59 (default 0)"))
                .put("label", prop("string", "Alarm label")),
                listOf("hour"))))
        put(fn("timer",
            "Set a countdown timer in seconds.",
            obj(JSONObject().put("seconds", prop("integer", "Timer length in seconds"))
                .put("label", prop("string", "Timer label")), listOf("seconds"))))
        put(fn("location",
            "Read last cached device location. Requires location permission and a recent GPS/network fix.",
            obj(JSONObject())))
        put(fn("torch",
            "Toggle the camera flashlight.",
            obj(JSONObject().put("enabled", prop("boolean", "true turns on, false turns off")))))
        put(fn("health",
            "Read battery percentage, temperature and voltage.", obj(JSONObject())))
        put(fn("notify_reply",
            "Reply to a notification with an inline reply action. Requires user approval before sending.",
            obj(JSONObject().put("key", prop("string", "Notification key from notifications tool"))
                .put("text", prop("string", "Reply text")), listOf("key", "text"))))
        put(fn("file_get",
            "Read a file as base64 from an accessible filesystem path or user-picked content URI. Max 15 MiB.",
            obj(JSONObject().put("path", prop("string", "File path or content URI")), listOf("path"))))
        put(fn("file_put",
            "Write base64 file content to an accessible path or user-picked content URI. Max 15 MiB. Requires user approval.",
            obj(JSONObject().put("path", prop("string", "Destination file path or content URI"))
                .put("base64", prop("string", "Base64 file content")), listOf("path", "base64"))))
        put(fn("files_search",
            "Search filenames below an accessible directory.",
            obj(JSONObject().put("path", prop("string", "Directory path"))
                .put("query", prop("string", "Filename substring")), listOf("query"))))
        put(fn("files_count",
            "Count files by extension below an accessible directory.",
            obj(JSONObject().put("path", prop("string", "Directory path")))))
        put(fn("notifications_action",
            "Open, dismiss or reply to a notification. Reply requires user approval.",
            obj(JSONObject().put("key", prop("string", "Notification key"))
                .put("act", enumProp(listOf("open", "dismiss", "reply"), "Action"))
                .put("text", prop("string", "Reply text, required for reply")), listOf("key", "act"))))
        put(fn("files_list",
            "List files in a directory (default: app external storage). Returns name, path, directory flag, size.",
            obj(JSONObject().put("path", prop("string", "Directory path (filesystem or content:// URI)")))))
        put(fn("search_contacts",
            "Search contacts by name; returns name + phone number matches.",
            obj(JSONObject().put("query", prop("string", "Name substring to search")), listOf("query"))))
        put(fn("press_key",
            "Press a global/navigation key.",
            obj(JSONObject().put("key", enumProp(
                listOf("back", "home", "recents", "notifications", "quick_settings", "power", "lock", "wake"),
                "Key to press")), listOf("key"))))
        put(fn("scroll",
            "Scroll the screen in a direction (default down).",
            obj(JSONObject()
                .put("direction", enumProp(listOf("down", "up", "left", "right"), "Scroll direction (default down)"))
                .put("durationMs", prop("integer", "Gesture duration in ms (default 400)")))))
        put(fn("schedule_list", "List schedules managed by the Hermes Bridge relay.", obj(JSONObject())))
        put(fn("schedule_create", "Create a relay schedule. Confirm with user before creating recurring jobs.",
            obj(JSONObject().put("name", prop("string", "Schedule name"))
                .put("prompt", prop("string", "Prompt sent to the connected phone when due"))
                .put("at", prop("string", "Local time HH:MM, 24-hour"))
                .put("timezone", prop("string", "IANA timezone, e.g. Asia/Kolkata"))
                .put("repeat", enumProp(listOf("once", "daily", "weekdays", "weekly"), "Repeat pattern")), listOf("name", "prompt", "at"))))
        put(fn("schedule_pause", "Pause a schedule by ID.", obj(JSONObject().put("id", prop("string", "Schedule ID")), listOf("id"))))
        put(fn("schedule_resume", "Resume a schedule by ID.", obj(JSONObject().put("id", prop("string", "Schedule ID")), listOf("id"))))
        put(fn("schedule_delete", "Delete a schedule by ID. Confirm with user first.", obj(JSONObject().put("id", prop("string", "Schedule ID")), listOf("id"))))
        put(fn("schedule_run", "Run a schedule immediately on the connected phone.", obj(JSONObject().put("id", prop("string", "Schedule ID")), listOf("id"))))
        put(fn("file_delete",
            "DESTRUCTIVE — permanently delete a single file. Requires user approval. Confirm the exact path with the user first.",
            obj(JSONObject().put("path", prop("string", "File path or content:// URI to delete")), listOf("path"))))


    }
}
