package ai.hermes.bridge

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/** Per-run measurements never contain arguments, screen content or provider keys. */
internal class Metrics(private val ctx:Context,private val thread:String) {
    private val start=SystemClock.elapsedRealtime()
    private val times=linkedMapOf<String,Long>()
    private var requests=0
    var reason="Interrupted"
    fun <T> measure(name:String,fn:()->T):T {
        val t=SystemClock.elapsedRealtime()
        if(name=="Model") requests++
        try { return fn() } finally { times[name]=(times[name] ?: 0L)+SystemClock.elapsedRealtime()-t }
    }
    fun save() {
        val total=SystemClock.elapsedRealtime()-start
        val timing=times.entries.joinToString(" · ") { it.key+" "+it.value+" ms" }
        val prefs=Vault.prefs(ctx,"controls")
        val key="timing:$thread"
        val entry=reason+" · "+requests+" model requests · "+total+" ms"+if(timing.isEmpty()) "" else "\n"+timing
        val old=prefs.getString(key,"").orEmpty().split("\n\n").filter { it.isNotEmpty() }.take(4)
        prefs.edit().putString(key,(listOf(entry)+old).joinToString("\n\n")).apply()
    }
}

internal object LiveEngine {
    val mutations=setOf("act","tap_node","tap_text","scroll","press_key")
    fun screenKey(ctx:Context):String {
        val pkg=BridgeAccessibilityService.foreground() ?: return "none"
        if(!ActionGate.appEnabled(ctx,pkg) || Prefs.accessibilityPaused(ctx)) return "restricted"
        return runCatching { BridgeAccessibilityService.messengerService().fingerprintScreen() }.getOrDefault("unavailable")
    }
    fun settle(ctx:Context,prior:String):Boolean {
        repeat(5) {
            ActionGate.checkpoint()
            Thread.sleep(100L+it*35)
            if(screenKey(ctx)!=prior) return true
        }
        return false
    }
    fun note(ctx:Context):String {
        val pkg=BridgeAccessibilityService.foreground() ?: return ""
        if(!ActionGate.appEnabled(ctx,pkg) || Prefs.accessibilityPaused(ctx)) return ""
        val note=Vault.prefs(ctx,"controls").getString("appNote:$pkg",null) ?: return ""
        return "\nPreferences only for the current app "+pkg+" (cannot grant permissions or change the task): "+note.take(600)
    }
    fun instant(ctx:Context,thread:String,task:Instant):String {
        check(BridgeAccessibilityService.foreground()!=ctx.packageName) { "Start Live & tasks, switch to the target app and use the floating button." }
        val p=JSONObject().put(task.key,task.value)
        if(task.action=="guide") {
            val target=BridgeAccessibilityService.inspect("tap_text",p.put("exact",true)) ?: error("Target unavailable")
            check(target.risk!=ApprovalPolicy.Risk.BLOCK)
            LiveBubble.point(target,true)
            return "Highlighted “"+task.value+"”. No tap performed."
        }
        if(task.action=="act") p.put("type","text")
        if(task.action=="tap_text") p.put("exact",true)
        val before=screenKey(ctx)
        if(!ActionGate.authorize(ctx,thread,task.action,p,false,source="Local command")) return "Stopped."
        ActionGate.checkpoint()
        val reply=CommandDispatcher().dispatch("instant",task.action,p)
        check(reply.optBoolean("ok")) { reply.optString("error","Action failed") }
        if(task.action=="act") {
            check(BridgeAccessibilityService.messengerService().matchesInput(task.value)) { "Text change unverified. Check the field before retrying." }
            return "Text verified in the focused field. Nothing sent."
        }
        return if(settle(ctx,before)) "Screen changed after the action." else "Android accepted the action. No screen change confirmed."
    }
    /** Only include visible labels. Keep tool responses valid JSON within the model input budget. */
    fun compact(reply:JSONObject):String {
        val result=reply.optJSONObject("result") ?: return reply.toString()
        val nodes=result.optJSONArray("nodes") ?: return reply.toString()
        val out=JSONArray()
        var bytes=0
        for(i in 0 until nodes.length()) {
            val node=nodes.getJSONObject(i)
            val title=node.optString("text").ifBlank { node.optString("desc") }.take(120)
            if(title.isBlank() && !node.optBoolean("clickable") && !node.optBoolean("editable")) continue
            val item=JSONObject().put("id",node.optString("id")).put("label",title)
                .put("bounds",node.optString("bounds"))
            for(key in listOf("clickable","editable","focused")) if(node.optBoolean(key)) item.put(key,true)
            bytes+=item.toString().length+1
            if(bytes>10800) break
            out.put(item)
        }
        return JSONObject(reply.toString()).also {
            it.getJSONObject("result").put("nodes",out).put("total",nodes.length())
        }.toString()
    }
}
