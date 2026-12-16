package ai.hermes.bridge

import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import org.json.JSONObject

/** One owner command. Never dispatch coordinates, a Send action, or an unverified second click. */
internal class MessengerFlow(private val task:NativeTask) {
    private val pkg=Integrations.packageFor(task.app)
    private val service=BridgeAccessibilityService.messengerService()
    private var entered=false
    private var selected=task.who
    private val queries=MessengerLabels.queries(task.who,task.draft!=null)
    private fun status(text:String) { ActionGate.activity.value=text }
    private fun guard() {
        ActionGate.checkpoint()
        check(BridgeAccessibilityService.messengerService()===service && !Prefs.accessibilityPaused(service)
            && ActionGate.appEnabled(service,pkg) && service.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked!=true) {
            "Unlock the phone and check Accessibility and app access."
        }
    }
    private fun Node.bounds()=Rect().also { getBoundsInScreen(it) }
    private fun Node.labels()=listOfNotNull(text,contentDescription).map { it.toString().trim() }
    private fun Node.id()=viewIdResourceName.orEmpty().substringAfterLast('/')
    private fun Node.matchesName(header:Boolean=false):Boolean = !isEditable && labels().any {
        MessengerLabels.matches(it,selected,header,task.draft!=null)
    }
    private class Screen(val nodes:List<Node>,val top:Int)
    private fun screen():Screen? {
        guard()
        val root=service.rootInActiveWindow ?: return null
        if(root.packageName?.toString()!=pkg) {
            check(!entered) { "App changed. Open the requested chat and retry." }
            return null
        }
        entered=true
        val items=mutableListOf<Node>()
        var count=0
        fun visit(n:Node,depth:Int) {
            if(++count>500 || depth>30 || n.packageName?.toString()!=pkg || n.isPassword) return
            if(n.isVisibleToUser && !n.bounds().isEmpty) items.add(n)
            for(i in 0 until n.childCount) {
                if(count>500) break
                n.getChild(i)?.let { visit(it,depth+1) }
            }
        }
        visit(root,0)
        val frame=root.bounds()
        return Screen(items,frame.top+minOf(frame.height()/3,(145*service.resources.displayMetrics.density).toInt()))
    }
    private fun Screen.top(n:Node)=n.bounds().centerY()<top
    private fun Screen.title()=nodes.firstOrNull { top(it) && it.matchesName(true) }
    private fun Screen.composer()=nodes.singleOrNull { it.isEditable && !top(it) && it.isEnabled &&
        (it.id()=="entry" || task.app=="telegram") }
    private fun Screen.searchField()=nodes.singleOrNull { it.isEditable && top(it) && it.isEnabled }
    private fun Screen.searchButton()=nodes.filter { n-> top(n) && !n.isEditable &&
        (n.id() in setOf("menuitem_search","search_button","search","action_search") ||
        n.labels().any { it.lowercase().trimEnd('…','.') in setOf("search","search chats","search telegram","खोजें","खोज","सर्च करें","सर्च") }) }
        .maxByOrNull { if(it.isClickable) 1 else 0 }
    private fun waitFor(reason:String,limit:Long=5500L,predicate:(Screen)->Boolean):Screen {
        val end=SystemClock.elapsedRealtime()+limit
        while(SystemClock.elapsedRealtime()<end) {
            Thread.sleep(175)
            val view=screen() ?: continue
            if(predicate(view)) return view
        }
        error(reason)
    }
    private fun current(node:Node) {
        guard()
        check(node.refresh() && node.isVisibleToUser && node.isEnabled && !node.isPassword &&
            node.packageName?.toString()==pkg && service.rootInActiveWindow?.windowId==node.windowId) { "Screen changed. Check the chat." }
    }
    private fun click(n:Node) {
        val labels=n.labels()
        current(n)
        check(labels==n.labels()) { "Target changed." }
        var target=n
        for(depth in 0..3) {
            if(target.isClickable || target.actionList.any { it.id==Node.ACTION_CLICK }) break
            target=target.parent ?: error("Button unavailable.")
        }
        current(target)
        check(target.bounds().height()<=n.bounds().height()+ (100*service.resources.displayMetrics.density).toInt() &&
            target.actionList.any { it.id==Node.ACTION_CLICK } && target.performAction(Node.ACTION_CLICK)) {
            "The app did not expose a usable button. Tap it and retry."
        }
    }
    private fun Node.value()=if(isShowingHintText) "" else text?.toString().orEmpty()
    private fun fill(node:Node,value:String,previous:String="") {
        current(node)
        check(node.isEditable && node.value()==previous) { "Existing text preserved. Check the field." }
        val bundle=Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value) }
        check(node.performAction(Node.ACTION_SET_TEXT,bundle)) { "App did not accept typing." }
    }
    private fun Screen.results(query:String):List<Node> {
        val search=searchField() ?: return emptyList()
        if(!search.value().equals(query,true)) return emptyList()
        return nodes.filter { it.bounds().centerY()>search.bounds().bottom && it.matchesName() }
            .distinctBy { it.bounds() }
    }
    private fun selectResult(query:String):Boolean {
        status("Searching · "+query)
        val until=SystemClock.elapsedRealtime()+4500
        var last:Rect?=null
        var stableAt=0L
        while(SystemClock.elapsedRealtime()<until) {
            Thread.sleep(190)
            val page=screen() ?: continue
            if(page.searchField()==null && page.title()!=null && page.composer()!=null) return true
            val choices=page.results(query)
            check(choices.size<2) { "Multiple chats match “"+query+"”. Open the correct one and retry." }
            val row=choices.firstOrNull()
            if(row==null) last=null
            if(row!=null) {
                val now=SystemClock.elapsedRealtime()
                if(row.bounds()!=last) { last=row.bounds();stableAt=now }
                else if(now-stableAt>=480) {
                    val fresh=screen()?.results(query)?.singleOrNull() ?: continue
                    if(fresh.bounds()!=last) continue
                    if(task.draft!=null && query!=task.who && fresh.labels().any {
                        MessengerLabels.matches(it,query,false) && !MessengerLabels.matches(it,task.who,false)
                    }) selected=query
                    click(fresh)
                    return true
                }
            }
        }
        return false
    }
    private fun search(view:Screen) {
        var page=view
        if(page.searchField()==null) {
            status("Opening search…")
            click(page.searchButton() ?: error("Search button missing. Open the chats list and retry."))
            page=waitFor("Search opened but no search field appeared.") { it.searchField()!=null }
        }
        val first=page.searchField() ?: error("Search field moved. Retry.")
        val initial=first.value()
        check(initial.isEmpty() || queries.any { initial.equals(it,true) }) {
            "Another search is open. Clear its text and retry."
        }
        var previous=initial
        for(query in queries.drop(queries.indexOfFirst { initial.equals(it,true) }.coerceAtLeast(0))) {
            val field=screen()?.searchField() ?: error("Search field closed. Retry.")
            if(!query.equals(previous,true)) {
                fill(field,query,previous)
                previous=query
            }
            if(selectResult(query)) return
        }
        val query=queries.last()
        val results=screen() ?: error("Search results unavailable.")
        val field=results.searchField() ?: error("Search field closed.")
        val candidates=results.nodes.filter { !it.isEditable && it.bounds().centerY()>field.bounds().bottom }
            .flatMap { it.labels() }.map { MessengerLabels.candidate(it) }
            .filter { MessengerLabels.related(it,query) }.distinct()
        if(task.draft!=null && candidates.isNotEmpty()) {
            status("Choose the matching chat")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                J.toast(service,"Similar names. Tap the right chat within 20 seconds to draft.")
            }
            waitFor("No matching chat selected. Use the exact name from Telegram.",20000) { s ->
                if(s.searchField()!=null || s.composer()==null) false
                else {
                    val chosen=candidates.singleOrNull { name -> s.nodes.any { n ->
                        s.top(n) && !n.isEditable && n.labels().any { MessengerLabels.matches(it,name,true) }
                    } }
                    if(chosen!=null) selected=chosen
                    chosen!=null
                }
            }
            return
        }
        error("No exact result for “"+task.who+"”. Check the spelling or use the full chat title.")
    }
    fun run(ctx:Context,thread:String,markCall:()->Unit):String {
        val approval=JSONObject().put("contact",task.who).put("message",task.draft)
        if(!ActionGate.authorize(ctx,thread,task.action,approval,false,source="Your command")) return "Stopped. No action approved."
        guard()
        val launch=ctx.packageManager.getLaunchIntentForPackage(pkg) ?: error("Install or enable "+task.app+".")
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        status("Opening "+task.app+"…")
        val manual="Chat title could not be verified. Check the name and retry."
        var view=waitFor("No chat list or search control detected. Unlock "+task.app+" and open Chats.",8000) {
            it.composer()!=null || it.searchField()!=null || it.searchButton()!=null
        }
        if(view.title()==null && view.composer()!=null && view.searchField()==null) {
            val back=view.nodes.firstOrNull { n->view.top(n) && n.labels().any {
                it.lowercase() in setOf("back","go back","navigate up","वापस","पीछे")
            } }
            if(back!=null) click(back)
            else {
                current(view.composer() ?: error(manual))
                check(service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) {
                    "Could not return to Chats."
                }
            }
            view=waitFor("Return to the chats list and retry.") {
                it.composer()==null && (it.searchButton()!=null || it.searchField()!=null)
            }
        }
        if(view.title()==null || view.searchField()!=null || view.composer()==null) search(view)
        status("Checking chat…")
        view=waitFor("Opened a result but could not verify its title and message field.") {
            it.title()!=null && it.searchField()==null && it.composer()!=null
        }
        val title=view.title() ?: error(manual)
        current(title)
        check(title.matchesName(true)) { manual }
        val body=task.draft
        if(body!=null) {
            status("Checking draft…")
            val field=view.composer() ?: error(manual)
            when(MessengerLabels.draft(field.value(),body)) {
                MessengerLabels.Draft.WRITE -> fill(field,body)
                MessengerLabels.Draft.PRESERVE -> error("Existing draft preserved. Check the chat before retrying.")
                MessengerLabels.Draft.VERIFY -> Unit
            }
            waitFor("Could not verify the draft. Check the chat before retrying.") {
                it.title()!=null && it.composer()?.value()==body
            }
            return "Draft verified in “"+selected+"”. Nothing sent."
        }
        val call=view.nodes.singleOrNull { n->view.top(n) && !n.isEditable && n.isClickable &&
            (n.id() in setOf("menuitem_voice_call","voice_call") || n.labels().any { NativeTask.voiceControl(it) }) &&
            n.labels().none { it.contains("video",true) || it.contains("वीडियो") } }
            ?: error("Opened the chat. Use its voice call button manually. No unique call button was visible.")
        markCall()
        current(title)
        check(title.matchesName(true)) { manual }
        click(call)
        return "Tapped voice call once in "+task.app+" for "+task.who+". Check the app for confirmation or connection."
    }
}
