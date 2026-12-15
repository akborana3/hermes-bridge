package ai.hermes.bridge

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Rect
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import org.json.JSONArray
import org.json.JSONObject

/**
 * Accessibility service: builds the observe() snapshot tree and performs
 * tap/swipe/text/back/home/recents via dispatchGesture + GLOBAL_ACTION_*.
 * Node cap 400; can be paused from the UI for security.
 */
class BridgeAccessibilityService : AccessibilityService() {

    private val snapshotNodes = LinkedHashMap<String, AccessibilityNodeInfo>()
    private var snapshotGeneration = 0L
    companion object {
        const val TAG = "BridgeAcc"
        const val NODE_CAP = 400
        const val MAX_DEPTH = 30

        @Volatile private var instance: BridgeAccessibilityService? = null

        fun isConnected(): Boolean = instance != null

        /** Only the local task runner can request this single reviewed action. Never retry a click. */
        internal fun sendReviewedDraft(name: String, body: String): Boolean {
            val svc = instance ?: return false
            val pkg = "com.whatsapp"
            val end = android.os.SystemClock.elapsedRealtime() + 7500L
            var entered = false
            while (android.os.SystemClock.elapsedRealtime() < end) {
                Thread.sleep(160)
                if (PhoneAgent.cancelled || ActionGate.paused.value || instance !== svc ||
                    Prefs.accessibilityPaused(svc) || !ActionGate.appEnabled(svc,pkg)) return false
                val root = svc.rootInActiveWindow ?: continue
                if (root.packageName?.toString() != pkg) {
                    if (entered) return false
                    continue
                }
                entered = true
                fun view(id: String) = root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")
                    .filter { it.isVisibleToUser && it.packageName?.toString()==pkg }.singleOrNull()
                val header = view("conversation_contact_name") ?: continue
                val entry = view("entry") ?: continue
                val send = view("send") ?: continue
                if (!entry.isEditable || !send.isClickable || !send.isEnabled || entry.isPassword) continue
                if (!PersonalTask.verifiedDraft(name,body,header.text?.toString(),entry.text?.toString())) continue
                if (svc.rootInActiveWindow?.windowId != root.windowId || !send.refresh() ||
                    !entry.refresh() || !header.refresh() || PhoneAgent.cancelled || ActionGate.paused.value ||
                    !PersonalTask.verifiedDraft(name,body,header.text?.toString(),entry.text?.toString())) return false
                return send.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            return false
        }
        // Only execute semantic search controls. Never infer an arbitrary button from screen text.
        internal fun trySearch(action: String, p: JSONObject, request: String): Boolean {
            if (action !in setOf("tap_text","act")) return false
            val svc = instance ?: return false
            val root = svc.rootInActiveWindow ?: return false
            val pkg = root.packageName?.toString() ?: return false
            if (!ActionGate.appEnabled(svc,pkg) || Prefs.accessibilityPaused(svc) ||
                PhoneAgent.cancelled || ActionGate.paused.value) return false
            val type = if (action=="tap_text") "label" else p.optString("type")
            val value = p.optString("text").trim()
            val ids = when (type) {
                "text" -> {
                    if (value.isBlank() || value.length>100 || !request.contains(value,true)) return false
                    listOf("search_src_text","search_input","search_edit_text")
                }
                "label","tap" -> {
                    if (type=="label" && !value.equals("Search",true)) return false
                    listOf("menuitem_search","menu_search","action_search","search_button")
                }
                else -> return false
            }
            val target = ids.flatMap { root.findAccessibilityNodeInfosByViewId("$pkg:id/$it") }
                .filter { it.isVisibleToUser && it.isEnabled && !it.isPassword && it.packageName?.toString()==pkg }
                .singleOrNull() ?: return false
            if (type=="tap") {
                val bounds = Rect()
                target.getBoundsInScreen(bounds)
                if (!bounds.contains(p.optInt("x",-1),p.optInt("y",-1))) return false
            }
            if (root.windowId != svc.rootInActiveWindow?.windowId || !target.refresh()) return false
            if (type=="text") {
                if (!target.isEditable || !target.isFocused || target.isPassword) return false
                val args = Bundle()
                args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value)
                return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)
            }
            return target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        }

        fun foreground(): String? = instance?.rootInActiveWindow?.packageName?.toString()
        fun tools(action: String, p: JSONObject): JSONObject {
            val svc = instance ?: error("accessibility service not connected")
            check(!Prefs.accessibilityPaused(svc)) { "accessibility paused by user" }
            return svc.extraAction(action, p)
        }
        private val eventBuffer = ArrayDeque<JSONObject>()
        @Volatile var captureEvents = false
        @Synchronized fun events(): JSONArray = JSONArray(eventBuffer.toList())
        @Synchronized private fun addEvent(event: JSONObject) {
            if (eventBuffer.size >= 200) eventBuffer.removeFirst()
            eventBuffer.addLast(event)
        }

        fun observe(): JSONObject {
            val svc = instance ?: throw IllegalStateException("accessibility service not connected")
            if (Prefs.accessibilityPaused(svc)) throw IllegalStateException("accessibility paused by user")
            return svc.buildSnapshot()
        }

        fun act(params: JSONObject): JSONObject {
            val svc = instance ?: throw IllegalStateException("accessibility service not connected")
            if (Prefs.accessibilityPaused(svc)) throw IllegalStateException("accessibility paused by user")
            svc.performAct(params)
            return JSONObject().put("done", true)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        BridgeContextHolder.init(this)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event != null && captureEvents && !Prefs.accessibilityPaused(this)) addEvent(JSONObject()
            .put("time", System.currentTimeMillis()).put("type", event.eventType)
            .put("app", event.packageName?.toString() ?: "").put("text", event.text.joinToString(" ")))
    }

    override fun onInterrupt() {}

    private fun buildSnapshot(): JSONObject {
        snapshotNodes.values.forEach { it.recycle() }
        snapshotNodes.clear()
        snapshotGeneration++
        val root = rootInActiveWindow
        val out = JSONObject()
        out.put("app", root?.packageName?.toString() ?: "")
        out.put("activity", "")
        val nodes = JSONArray()
        if (root != null) walk(root, 0, nodes)
        // Empty snapshot usually means the active window is not in our tree
        // (secure screen, app switching). Retry once after a short delay.
        if (root == null || nodes.length() == 0) {
            try { Thread.sleep(150) } catch (_: InterruptedException) {}
            val retry = rootInActiveWindow
            if (retry != null) {
                out.put("app", retry.packageName?.toString() ?: "")
                walk(retry, 0, nodes)
            }
        }
        out.put("nodes", nodes)
        return out
    }

    private fun walk(node: AccessibilityNodeInfo, depth: Int, out: JSONArray) {
        if (out.length() >= NODE_CAP || depth > MAX_DEPTH || node.isPassword || !ActionGate.appEnabled(this,node.packageName?.toString().orEmpty())) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (node.isVisibleToUser && rect.width() > 0 && rect.height() > 0) {
            val n = JSONObject()
            val id = "node-$snapshotGeneration-${out.length()}"
            snapshotNodes[id] = AccessibilityNodeInfo.obtain(node)
            n.put("id", id)
            n.put("resource_id", node.viewIdResourceName ?: "")
            n.put("focusable", node.isFocusable)
            n.put("editable", node.isEditable)
            n.put("text", node.text?.toString() ?: "")
            n.put("desc", node.contentDescription?.toString() ?: "")
            n.put("cls", node.className?.toString() ?: "")
            n.put("clickable", node.isClickable)
            n.put("bounds", "[${rect.left},${rect.top}][${rect.right},${rect.bottom}]")
            n.put("focused", node.isFocused)
            out.put(n)
        }
        for (i in 0 until node.childCount) {
            if (out.length() >= NODE_CAP) break
            node.getChild(i)?.let { walk(it, depth + 1, out) }
        }
    }

    private fun extraAction(action: String, p: JSONObject): JSONObject {
        fun matching(): JSONArray {
            val all = buildSnapshot().getJSONArray("nodes")
            val found = JSONArray()
            for (i in 0 until all.length()) {
                val n = all.getJSONObject(i)
                val text = p.optString("text")
                val match = if (p.optBoolean("exact")) n.optString("text") == text || n.optString("desc") == text
                    else n.optString("text").contains(text, true) || n.optString("desc").contains(text, true)
                if (match && (p.optString("cls").isEmpty() || n.optString("cls").contains(p.optString("cls"), true)) &&
                    (!p.has("clickable") || n.optBoolean("clickable") == p.getBoolean("clickable"))) found.put(n)
            }
            return found
        }
        when (action) {
            "find_nodes", "wait", "tap_text" -> {
                val deadline = android.os.SystemClock.elapsedRealtime() + if (action == "wait") p.optLong("timeoutMs", 10000).coerceIn(0, 25000) else 0
                var nodes: JSONArray
                do {
                    nodes = matching()
                    if (nodes.length() > 0 || android.os.SystemClock.elapsedRealtime() >= deadline) break
                    Thread.sleep(200)
                } while (true)
                if (action == "tap_text") {
                    require(p.optString("text").isNotEmpty()) { "text required" }
                    check(nodes.length() > 0) { "text not found" }
                    var node = snapshotNodes[nodes.getJSONObject(0).getString("id")]
                    while (node != null && !node.isClickable) node = node.parent
                    if (node != null) check(node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "click failed" }
                    else {
                        val bounds = Regex("-?\\d+").findAll(nodes.getJSONObject(0).getString("bounds")).map { it.value.toInt() }.toList()
                        extraAction("long_press", JSONObject().put("x",(bounds[0]+bounds[2])/2).put("y",(bounds[1]+bounds[3])/2).put("durationMs",50))
                    }
                    return JSONObject().put("done", true)
                }
                return JSONObject().put("nodes", nodes).put("found", nodes.length() > 0).put("timed_out", nodes.length() == 0 && action == "wait")
            }
            "describe_node" -> {
                val id = p.getString("node_id")
                val node = snapshotNodes[id] ?: error("node not found in last observe snapshot: $id")
                check(node.refresh()) { "node is stale; observe again" }
                val b = Rect(); node.getBoundsInScreen(b)
                return JSONObject().put("id", id).put("text", node.text?.toString() ?: "")
                    .put("desc", node.contentDescription?.toString() ?: "").put("cls", node.className?.toString() ?: "")
                    .put("clickable", node.isClickable).put("focusable", node.isFocusable).put("editable", node.isEditable)
                    .put("bounds", "[${b.left},${b.top}][${b.right},${b.bottom}]")
            }
            "press_key" -> {
                val key = p.optString("key")
                if (key == "wake") {
                    val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
                    @Suppress("DEPRECATION") val lock = pm.newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP, "hermes:wake")
                    lock.acquire(1500); lock.release()
                } else {
                    val code = when (key) {
                        "back" -> GLOBAL_ACTION_BACK; "home" -> GLOBAL_ACTION_HOME; "recents" -> GLOBAL_ACTION_RECENTS
                        "notifications" -> GLOBAL_ACTION_NOTIFICATIONS; "quick_settings" -> GLOBAL_ACTION_QUICK_SETTINGS
                        "power", "power_menu" -> GLOBAL_ACTION_POWER_DIALOG
                        "lock" -> if (android.os.Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_LOCK_SCREEN else error("requires Android 9")
                        "take_screenshot" -> if (android.os.Build.VERSION.SDK_INT >= 28) GLOBAL_ACTION_TAKE_SCREENSHOT else error("requires Android 9")
                        else -> error("unknown key: $key")
                    }
                    check(performGlobalAction(code)) { "global action rejected" }
                }
            }
            "long_press", "drag", "pinch", "scroll" -> {
                val d = resources.displayMetrics
                val x = p.optInt("x", d.widthPixels/2); val y = p.optInt("y", d.heightPixels/2)
                val duration = p.optLong("durationMs", if (action == "long_press") 700 else 400).coerceIn(1, 10000)
                val builder = GestureDescription.Builder()
                if (action == "pinch") {
                    val spread = p.optBoolean("out", p.optDouble("scale", 2.0) > 1)
                    val near = 40; val far = (d.widthPixels/3).coerceAtLeast(80)
                    val a = if (spread) near else far; val b = if (spread) far else near
                    builder.addStroke(GestureDescription.StrokeDescription(PathFactory.line(x-a,y,x-b,y),0,duration))
                    builder.addStroke(GestureDescription.StrokeDescription(PathFactory.line(x+a,y,x+b,y),0,duration))
                } else {
                    var x2 = p.optInt("x2", x); var y2 = p.optInt("y2", y)
                    var x1 = x; var y1 = y
                    if (action == "scroll") when (p.optString("direction", "down")) {
                        "down" -> { y1 = d.heightPixels*3/4; y2 = d.heightPixels/4 }
                        "up" -> { y1 = d.heightPixels/4; y2 = d.heightPixels*3/4 }
                        "left" -> { x1 = d.widthPixels/4; x2 = d.widthPixels*3/4 }
                        "right" -> { x1 = d.widthPixels*3/4; x2 = d.widthPixels/4 }
                        else -> error("invalid direction")
                    }
                    builder.addStroke(GestureDescription.StrokeDescription(PathFactory.line(x1,y1,x2,y2),0,duration))
                }
                val latch = java.util.concurrent.CountDownLatch(1)
                var completed = false
                android.os.Handler(mainLooper).post {
                    if (!dispatchGesture(builder.build(), object : GestureResultCallback() {
                        override fun onCompleted(g: GestureDescription?) { completed = true; latch.countDown() }
                        override fun onCancelled(g: GestureDescription?) { latch.countDown() }
                    }, null)) latch.countDown()
                }
                check(latch.await(duration+3000, java.util.concurrent.TimeUnit.MILLISECONDS) && completed) { "gesture cancelled or rejected" }
            }
            else -> error("unknown accessibility action")
        }
        return JSONObject().put("done", true)
    }

    private fun performAct(params: JSONObject) {
        when (params.optString("type")) {
            "tap" -> tap(params.optInt("x"), params.optInt("y"))
            "swipe" -> swipe(
                params.optInt("x"), params.optInt("y"),
                params.optInt("x2"), params.optInt("y2")
            )
            "text" -> inputText(params.optString("text", ""))
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            else -> throw IllegalArgumentException("unknown act type: ${params.optString("type")}")
        }
    }

    private fun tap(x: Int, y: Int) {
        val stroke = GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(PathFactory.point(x, y), 0, 50)
        ).build()
        dispatchGesture(stroke, null, null)
    }

    private fun swipe(x: Int, y: Int, x2: Int, y2: Int) {
        val stroke = GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(PathFactory.line(x, y, x2, y2), 0, 300)
        ).build()
        dispatchGesture(stroke, null, null)
    }

    private fun inputText(text: String) {
        val node = findFocusedEditable() ?: throw IllegalStateException("no focused editable field")
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            Log.w(TAG, "ACTION_SET_TEXT failed")
        }
    }

    private fun findFocusedEditable(): AccessibilityNodeInfo? {
        var root = rootInActiveWindow ?: return null
        if (root.isFocused && root.isEditable) return root
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst()
            if (n.isFocused && n.isEditable) return n
            for (i in 0 until n.childCount) n.getChild(i)?.let { queue.add(it) }
        }
        return null
    }
}

/** android.graphics.Path helpers kept separate for testability. */
object PathFactory {
    fun point(x: Int, y: Int): android.graphics.Path =
        android.graphics.Path().apply { moveTo(x.toFloat(), y.toFloat()) }

    fun line(x: Int, y: Int, x2: Int, y2: Int): android.graphics.Path =
        android.graphics.Path().apply {
            moveTo(x.toFloat(), y.toFloat())
            lineTo(x2.toFloat(), y2.toFloat())
        }
}
