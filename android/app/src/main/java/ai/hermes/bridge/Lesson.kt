package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject

/** Demonstrations contain only reviewed navigation labels. Replay always re-resolves the foreground. */
internal object Lesson {
    fun play(ctx:Context,thread:String,id:String):String {
        val saved=JSONArray(Vault.prefs(ctx,"controls").getString("routines:$thread","[]"))
        val record=(0 until saved.length()).map { saved.getJSONObject(it) }.singleOrNull { it.optString("id")==id }
            ?: error("Choose a saved lesson from Live & tasks.")
        val steps=record.getJSONArray("steps")
        check(steps.length() in 1..10)
        val pkg=steps.getJSONObject(0).getString("pkg")
        check(ActionGate.appEnabled(ctx,pkg))
        check(steps.length()==(0 until steps.length()).count { steps.getJSONObject(it).getString("pkg")==pkg })
        val open=JSONObject().put("pkg",pkg)
        check(ActionGate.authorize(ctx,thread,"open_app",open,false,source="Saved navigation"))
        val launch=ctx.packageManager.getLaunchIntentForPackage(pkg) ?: error("App not installed")
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        for(i in 0 until steps.length()) {
            ActionGate.checkpoint()
            val label=steps.getJSONObject(i).getString("label")
            require(EngineRules.validName(label))
            val p=JSONObject().put("text",label).put("exact",true)
            val until=android.os.SystemClock.elapsedRealtime()+4500
            var target:GestureTarget?=null
            while(android.os.SystemClock.elapsedRealtime()<until && target==null) {
                Thread.sleep(180)
                ActionGate.checkpoint()
                if(BridgeAccessibilityService.foreground()==pkg) target=runCatching { BridgeAccessibilityService.inspect("tap_text",p) }.getOrNull()
            }
            check(target?.pkg==pkg && target?.risk==ApprovalPolicy.Risk.ROUTINE) { "Step "+(i+1)+" requires manual input. No more taps." }
            ActionGate.activity.value="Navigation · "+(i+1)+" of "+steps.length()
            val before=LiveEngine.screenKey(ctx)
            check(ActionGate.authorize(ctx,thread,"tap_text",p,false,source="Saved navigation"))
            ActionGate.checkpoint()
            check(BridgeAccessibilityService.foreground()==pkg && target==BridgeAccessibilityService.inspect("tap_text",p))
            val result=CommandDispatcher().dispatch("navigation","tap_text",p)
            check(result.optBoolean("ok") && LiveEngine.settle(ctx,before)) { "No verified change. Review the current screen." }
        }
        return "Replayed "+steps.length()+" navigation steps with screen changes. Check the final screen."
    }
}
