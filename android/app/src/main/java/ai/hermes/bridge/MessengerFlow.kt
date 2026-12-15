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
        MessengerLabels.matches(it,task.who,header)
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
        return Screen(items,frame.top+minOf(frame.height()/4,(105*service.resources.displayMetrics.density).toInt()))
    }
    private fun Screen.top(n:Node)=n.bounds().centerY()<top
    private fun Screen.title()=nodes.filter { top(it) && it.matchesName(true) }.singleOrNull()
    private fun Screen.composer()=nodes.singleOrNull { it.isEditable && !top(it) && it.isEnabled &&
        (it.id()=="entry" || task.app=="telegram") }
    private fun Screen.searchField()=nodes.singleOrNull { it.isEditable && top(it) && it.isEnabled }
    private fun Screen.searchButton()=nodes.singleOrNull { n-> top(n) && !n.isEditable &&
        (n.id() in setOf("menuitem_search","search_button","search") ||
        n.labels().any { it.lowercase() in setOf("search","search chats","खोजें","खोज","सर्च करें") }) }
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
        repeat(3) {
            if(!target.isClickable) target=target.parent ?: error("Button unavailable.")
        }
        current(target)
        check(target.isClickable && target.performAction(Node.ACTION_CLICK)) { "App did not accept the tap." }
    }
    private fun Node.value()=if(isShowingHintText) "" else text?.toString().orEmpty()
    private fun fill(node:Node,value:String) {
        current(node)
        check(node.isEditable && node.value().isEmpty()) { "Existing text preserved. Check the field." }
        val bundle=Bundle().apply { putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,value) }
        check(node.performAction(Node.ACTION_SET_TEXT,bundle)) { "App did not accept typing." }
    }
    private fun Screen.result():Node? {
        val search=searchField() ?: return null
        val matches=nodes.filter { it.bounds().centerY()>search.bounds().bottom && it.matchesName() }
        check(matches.size<=1) { "Multiple matches. Open the right chat manually and retry." }
        return matches.singleOrNull()
    }
    fun run(ctx:Context,thread:String,markCall:()->Unit):String {
        val approval=JSONObject().put("contact",task.who).put("message",task.draft)
        if(!ActionGate.authorize(ctx,thread,task.action,approval,false,source="Your command")) return "Stopped. No action approved."
        guard()
        val launch=ctx.packageManager.getLaunchIntentForPackage(pkg) ?: error("Install or enable "+task.app+".")
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        ActionGate.activity.value="Finding "+task.who
        val manual="Open the exact chat in "+task.app+" and retry. No verified match."
        var view=waitFor(manual,8000) { it.title()!=null || it.composer()!=null || it.searchField()!=null || it.searchButton()!=null }
        if(view.title()==null && view.composer()!=null) {
            val back=view.nodes.singleOrNull { n->view.top(n) && n.labels().any { it.lowercase() in setOf("back","go back","navigate up","वापस") } }
            click(back ?: error(manual))
            view=waitFor(manual) { it.composer()==null && it.searchButton()!=null }
        }
        if(view.title()==null || view.searchField()!=null || view.composer()==null) {
            if(view.searchField()==null) {
                click(view.searchButton() ?: error(manual))
                view=waitFor(manual) { it.searchField()!=null }
            }
            val search=view.searchField() ?: error(manual)
            if(!search.value().equals(task.who,true)) fill(search,task.who)
            Thread.sleep(500)
            waitFor(manual) { it.searchField()?.value()?.equals(task.who,true)==true && it.result()!=null }
            Thread.sleep(350)
            view=screen() ?: error(manual)
            check(view.searchField()?.value()?.equals(task.who,true)==true) { manual }
            click(view.result() ?: error(manual))
        }
        view=waitFor(manual) { it.title()!=null && it.searchField()==null && it.composer()!=null }
        val title=view.title() ?: error(manual)
        current(title)
        check(title.matchesName(true)) { manual }
        val body=task.draft
        if(body!=null) {
            val field=view.composer() ?: error(manual)
            when(MessengerLabels.draft(field.value(),body)) {
                MessengerLabels.Draft.WRITE -> fill(field,body)
                MessengerLabels.Draft.PRESERVE -> error("Existing draft preserved. Check the chat before retrying.")
                MessengerLabels.Draft.VERIFY -> Unit
            }
            waitFor("Could not verify the draft. Check the chat before retrying.") {
                it.title()!=null && it.composer()?.value()==body
            }
            return "Draft verified in “"+task.who+"”. Nothing sent."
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
