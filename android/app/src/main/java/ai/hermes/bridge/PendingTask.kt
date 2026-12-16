package ai.hermes.bridge

import android.content.Context
import org.json.JSONObject

/** One encrypted checkpoint per chat. A blank tombstone prevents resurrecting old successful work. */
internal class PendingTask private constructor(
    private val ctx:Context, private val thread:String, val original:String, val resumed:Boolean,
    private val data:JSONObject
) {
    val progress get()=data.optString("progress")
    val blocked get()=data.optString("uncertain")
    val attachment get()=data.optBoolean("attachment")
    private fun save() {
        check(store(ctx).edit().putString(thread,data.toString()).commit()) { "Cannot save progress." }
    }
    fun before(name:String) {
        if(name in readOnly) return
        data.put("uncertain",name)
        save()
    }
    fun after(name:String,ok:Boolean,detail:String) {
        if(name !in readOnly && ok) data.put("uncertain","")
        val log=progress+"\n"+name+" "+(if(ok) "ok" else "failed")+
            if(name in setOf("observe","wait","open_app","find_nodes","current_app")) " "+detail.take(150) else ""
        data.put("progress",log.takeLast(1800))
        save()
    }
    fun finish() = clear(ctx,thread)
    companion object {
        private val readOnly=setOf("observe","find_nodes","wait","screen_hash","current_app","health","device_info",
            "agenda","location","screenshot","notifications","search_contacts","call_log","sms_list","terminal","file_get","clipboard_read")
        private fun store(ctx:Context)=Vault.prefs(ctx,"task_checkpoints")
        fun clear(ctx:Context,thread:String) { store(ctx).edit().putString(thread,"").apply() }
        fun begin(ctx:Context,thread:String,input:String,attached:Boolean):PendingTask? {
            val retry=!attached && NativeTask.retry(input)
            val data=if(retry) {
                val saved=store(ctx).getString(thread,null)
                if(saved=="") return null
                if(saved!=null) JSONObject(saved) else {
                    // Prior releases recorded errors and subsequent retry turns as chat messages.
                    val rows=ChatStore.messages(ctx,thread,300)
                    val i=rows.indexOfLast { it.role==ChatStore.ROLE_USER && !NativeTask.retry(it.text) }
                    if(i<0) return null
                    val tail=rows.drop(i+1).takeWhile { it.role!=ChatStore.ROLE_USER }
                    if(tail.none { it.role==ChatStore.ROLE_BOT && it.text.startsWith("Direct AI error:") }) return null
                    val text=rows[i].text
                    val old=JSONObject().put("original",text)
                    val steps=tail.filter { it.role==ChatStore.ROLE_TOOL && it.extra!="plan" }
                    old.put("progress",steps.joinToString { it.extra+" "+it.status }.takeLast(800))
                    if(NativeTask.parse(text)?.draft==null && steps.any { it.extra !in readOnly && it.extra!="open_app" })
                        old.put("uncertain","previous phone action")
                    old
                }
            } else JSONObject().put("original",input).put("attachment",attached)
            val queued=data.optBoolean("queued")
            data.remove("queued")
            if(!retry) TaskShelf.replace(ctx,thread,data)
            return PendingTask(ctx,thread,data.getString("original"),retry && !queued,data).also { if(retry) it.save() }
        }
    }
}
