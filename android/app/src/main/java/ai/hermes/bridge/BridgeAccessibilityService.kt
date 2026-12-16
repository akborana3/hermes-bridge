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

internal data class GestureTarget(val pkg:String,val window:Int,val rect:Rect,val label:String,val risk:ApprovalPolicy.Risk)

/**
 * Accessibility service: builds the observe() snapshot tree and performs
 * tap/swipe/text/back/home/recents via dispatchGesture + GLOBAL_ACTION_*.
 * Node cap 400; can be paused from the UI for security.
 */
class BridgeAccessibilityService : AccessibilityService() {

    private val snapshotNodes = LinkedHashMap<String, AccessibilityNodeInfo>()
    private var snapshotGeneration = 0L
    private val fingerprints=mutableMapOf<String,List<Any?>>()
    private fun fingerprint(n:AccessibilityNodeInfo)=listOf(n.windowId,n.packageName?.toString(),n.className?.toString(),
        n.viewIdResourceName,n.text?.toString(),n.contentDescription?.toString(),n.isClickable,n.isEditable,
        Rect().also { n.getBoundsInScreen(it) })
    @Synchronized private fun fresh(id:String):AccessibilityNodeInfo {
        val node=snapshotNodes[id] ?: error("Stale id. Observe again.")
        check(node.refresh() && node.isEnabled && node.isVisibleToUser && !node.isPassword &&
            node.windowId==rootInActiveWindow?.windowId && node.packageName?.toString()==foreground() &&
            fingerprints[id]==fingerprint(node)) { "Screen changed. Observe again." }
        return node
    }
    private fun clickVerified(source:AccessibilityNodeInfo):JSONObject {
        val node=AccessibilityNodeInfo.obtain(source)
        val pkg=node.packageName?.toString().orEmpty()
        val initial=fingerprint(node)
        var target=node
        repeat(5) { if(!target.isClickable) target=target.parent ?: error("Not clickable") }
        check(node.refresh() && fingerprint(node)==initial && !node.isPassword && node.isVisibleToUser &&
            target.refresh() && target.isClickable && !target.isPassword && target.isEnabled && target.isVisibleToUser &&
            target.packageName?.toString()==pkg && target.windowId==rootInActiveWindow?.windowId &&
            ActionGate.appEnabled(this,pkg) && !Prefs.accessibilityPaused(this) && !ActionGate.paused.value) { "Target changed" }
        check(target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) { "Android rejected tap" }
        return JSONObject().put("accepted",true)
    }
    companion object {
        const val TAG = "BridgeAcc"
        const val NODE_CAP = 400
        const val MAX_DEPTH = 30

        @Volatile private var instance: BridgeAccessibilityService? = null

        fun isConnected(): Boolean = instance != null
        internal fun messengerService() = instance ?: error("Enable Accessibility under Settings → Phone and retry.")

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
        internal fun inspect(action: String,p: JSONObject): GestureTarget? {
            val mode = if(action=="tap_node") "node" else if (action=="tap_text") "label" else if (action=="act") p.optString("type") else return null
            if (mode !in setOf("tap","text","label","node")) return null
            val service = instance ?: error("Enable Accessibility in Settings → Phone")
            check(!Prefs.accessibilityPaused(service)) { "Accessibility paused" }
            val root = service.rootInActiveWindow ?: error("No active screen")
            val pkg = root.packageName?.toString().orEmpty()
            check(ActionGate.appEnabled(service,pkg)) { "App access unavailable" }
            val query=p.optString("text")
            val x=p.optInt("x",-1)
            val y=p.optInt("y",-1)
            if(mode=="tap") require(x>=0 && y>=0) { "Missing tap position" }
            var chosen: AccessibilityNodeInfo? = null
            var size = Long.MAX_VALUE
            var count = 0
            fun visit(n:AccessibilityNodeInfo,depth:Int) {
                if (++count>NODE_CAP || depth>MAX_DEPTH || n.packageName?.toString()!=pkg) return
                val bounds=Rect().also { n.getBoundsInScreen(it) }
                val hit = bounds.contains(x,y)
                if(n.isPassword) {
                    check(!(hit || (mode=="text" && n.isFocused))) { "Password fields require manual input" }
                    return
                }
                if (n.isVisibleToUser && !bounds.isEmpty) {
                    if(mode=="tap" && hit) {
                        val area=bounds.width().toLong()*bounds.height()
                        if(area<=size) { size=area; chosen=n }
                    }
                    if(mode=="label" && query.isNotBlank()) {
                        val match=listOf(n.text,n.contentDescription).any {
                            if(p.optBoolean("exact")) it?.toString()?.equals(query,true)==true else it?.toString()?.contains(query,true)==true
                        }
                        if(match && n.className?.toString().orEmpty().contains(p.optString("cls"),true) &&
                            (!p.has("clickable") || n.isClickable==p.optBoolean("clickable"))) {
                            check(chosen==null) { "Multiple matches. Observe and select a unique node." }
                            chosen=n
                        }
                    }
                }
                for(i in 0 until n.childCount) {
                    if(count>=NODE_CAP) break
                    n.getChild(i)?.let { visit(it,depth+1) }
                }
            }
            if(mode=="node") chosen=AccessibilityNodeInfo.obtain(service.fresh(p.getString("node_id")))
            else if(mode=="text") chosen=service.findFocusedEditable() ?: error("Focus an editable field first")
            else visit(root,0)
            val node=chosen
            if(mode=="label") require(node!=null) { "Text not found" }
            val parts=mutableListOf<String>()
            var cursor=node
            var clickable=false
            val rect=Rect()
            node?.getBoundsInScreen(rect)
            for(level in 0..5) {
                val item=cursor ?: break
                check(!item.isPassword && item.packageName?.toString()==pkg) { "Protected field" }
                parts += item.viewIdResourceName.orEmpty().substringAfterLast('/')
                parts += item.contentDescription?.toString().orEmpty()
                parts += item.hintText?.toString().orEmpty()
                if(!item.isEditable) parts += item.text?.toString().orEmpty()
                if(item.isClickable || item.isEditable) {
                    clickable=true
                    if(!item.isEditable) {
                        for (i in 0 until minOf(item.childCount,12)) {
                            val child=item.getChild(i) ?: continue
                            if(!child.isPassword && !child.isEditable) {
                                parts += child.text?.toString().orEmpty()
                                parts += child.contentDescription?.toString().orEmpty()
                            }
                        }
                    }
                    break
                }
                cursor=item.parent
            }
            val label=parts.distinct().joinToString(" ").trim()
            val risk=ApprovalPolicy.gesture(label,node?.isEditable==true,false,clickable)
            return GestureTarget(pkg,root.windowId,rect,label,risk)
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
        if (instance === this) { LiveBubble.close(); instance = null }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if(event!=null && event.eventType==AccessibilityEvent.TYPE_VIEW_CLICKED && !event.isPassword) LiveBubble.demonstrated(this,event)
        if (event != null && !event.isPassword && captureEvents && !Prefs.accessibilityPaused(this)) addEvent(JSONObject()
            .put("time", System.currentTimeMillis()).put("type", event.eventType)
            .put("app", event.packageName?.toString() ?: "").put("text", event.text.joinToString(" ")))
    }

    override fun onInterrupt() {}

    @Synchronized private fun buildSnapshot(): JSONObject {
        fingerprints.clear()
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
            fingerprints[id]=fingerprint(node)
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
                val match = if (p.optBoolean("exact")) n.optString("text").equals(text,true) || n.optString("desc").equals(text,true)
                    else n.optString("text").contains(text, true) || n.optString("desc").contains(text, true)
                if (match && (p.optString("cls").isEmpty() || n.optString("cls").contains(p.optString("cls"), true)) &&
                    (!p.has("clickable") || n.optBoolean("clickable") == p.getBoolean("clickable"))) found.put(n)
            }
            return found
        }
        when (action) {
            "tap_node" -> return synchronized(this) { clickVerified(fresh(p.getString("node_id"))) }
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
                    check(nodes.length()==1) { "Multiple matches. Select one node." }
                    return synchronized(this) { clickVerified(fresh(nodes.getJSONObject(0).getString("id"))) }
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

    internal fun matchesInput(text:String):Boolean {
        val field=findFocusedEditable() ?: return false
        return !field.isPassword && field.isVisibleToUser && field.text?.toString()==text
    }
    // Compare a bounded tree without invalidating the ids from the latest observation.
    internal fun fingerprintScreen():String {
        val root=rootInActiveWindow ?: return "none"
        val pkg=root.packageName?.toString().orEmpty()
        check(ActionGate.appEnabled(this,pkg) && !Prefs.accessibilityPaused(this))
        var hash=root.windowId
        var count=0
        fun visit(n:AccessibilityNodeInfo,level:Int) {
            if(++count>NODE_CAP || level>MAX_DEPTH || n.isPassword || n.packageName?.toString()!=pkg) return
            if(n.isVisibleToUser) {
                hash=31*hash+fingerprint(n).hashCode()
                hash=31*hash+listOf(n.isFocused,n.isChecked,n.isSelected,n.isEnabled).hashCode()
            }
            for(i in 0 until n.childCount) {
                if(count>=NODE_CAP) break
                n.getChild(i)?.let { visit(it,level+1) }
            }
        }
        visit(root,0)
        return pkg+":"+hash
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
        check(dispatchGesture(stroke,null,null)) { "Android declined the gesture" }
    }

    private fun swipe(x: Int, y: Int, x2: Int, y2: Int) {
        val stroke = GestureDescription.Builder().addStroke(
            GestureDescription.StrokeDescription(PathFactory.line(x, y, x2, y2), 0, 300)
        ).build()
        check(dispatchGesture(stroke,null,null)) { "Android declined the gesture" }
    }

    private fun inputText(text: String) {
        val node = findFocusedEditable() ?: throw IllegalStateException("no focused editable field")
        check(node.isVisibleToUser && node.isEnabled && !node.isPassword &&
            ActionGate.appEnabled(this,node.packageName?.toString().orEmpty())) { "Field cannot be edited" }
        val args = Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            error("The field rejected text input")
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
