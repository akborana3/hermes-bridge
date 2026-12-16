package ai.hermes.bridge

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Serialized alongside the original v8 checkpoint so selecting a task never discards another. */
internal object TaskShelf {
    private fun store(ctx:Context)=Vault.prefs(ctx,"task_checkpoints")
    private fun queue(ctx:Context,thread:String)=JSONArray(store(ctx).getString("queue:$thread","[]"))
    fun active(ctx:Context,thread:String)=store(ctx).getString(thread,null)?.takeIf { it.isNotEmpty() }?.let { JSONObject(it) }
    @Synchronized fun list(ctx:Context,thread:String):List<JSONObject> {
        val items=queue(ctx,thread)
        return (0 until items.length()).map { items.getJSONObject(it) }
    }
    @Synchronized fun add(ctx:Context,thread:String,line:String):Boolean {
        val items=queue(ctx,thread)
        if(EngineRules.isStop(line) || line.isBlank() || items.length()>=40 || line.length>8000 || NativeTask.retry(line)) return false
        items.put(JSONObject().put("id",UUID.randomUUID().toString()).put("original",line.trim()).put("queued",true))
        return store(ctx).edit().putString("queue:$thread",items.toString()).commit()
    }
    @Synchronized fun replace(ctx:Context,thread:String,new:JSONObject) {
        val old=active(ctx,thread)
        val items=queue(ctx,thread)
        if(old!=null) {
            check(items.length()<40) { "Task queue full. Remove or finish a task first." }
            items.put(old.put("id",UUID.randomUUID().toString()).put("queued",false))
        }
        check(store(ctx).edit().putString(thread,new.toString()).putString("queue:$thread",items.toString()).commit())
    }
    @Synchronized fun pick(ctx:Context,thread:String,id:String,discard:Boolean=false):Boolean {
        if(PhoneAgent.running) return false
        val items=queue(ctx,thread)
        val index=(0 until items.length()).firstOrNull { items.getJSONObject(it).optString("id")==id } ?: return false
        val selected=items.remove(index) as JSONObject
        val edit=store(ctx).edit()
        if(!discard) {
            active(ctx,thread)?.let { items.put(it.put("id",UUID.randomUUID().toString()).put("queued",false)) }
            edit.putString(thread,selected.toString())
        }
        return edit.putString("queue:$thread",items.toString()).commit()
    }
    fun erase(ctx:Context,thread:String) {
        store(ctx).edit().remove("queue:$thread").putString(thread,"").apply()
        Vault.prefs(ctx,"controls").edit().remove("timing:$thread").remove("demo:$thread").remove("routines:$thread").apply()
    }
    fun dispatch(ctx:Context,thread:String,text:String) {
        if(thread=="relay" && AiProviders.getMode(ctx)!=AiProviders.MODE_DIRECT) {
            J.toast(ctx,"Switch to Direct first")
            return
        }
        if(PhoneAgent.running || ActionGate.paused.value) {
            J.toast(ctx,if(add(ctx,thread,text)) "Saved in Tasks" else "Resume or check your queue")
            return
        }
        ChatRecorder.user(ctx,thread,text)
        PhoneAgent.runFor(thread,text,ctx)
    }
}
