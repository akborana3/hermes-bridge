package ai.hermes.bridge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ai.hermes.bridge.ui.theme.HermesColor as H

@Composable
fun ControlStrip(talking: Boolean, voice: () -> Unit, studio: () -> Unit, stop: () -> Unit) {
    val paused = ActionGate.paused.value
    Column(Modifier.fillMaxWidth().padding(horizontal=14.dp).background(
        Brush.horizontalGradient(listOf(Color(0xFF202C3F),H.surfaceContainer)), RoundedCornerShape(18.dp)).padding(horizontal=14.dp,vertical=5.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(if(paused) H.accent2 else H.lime, RoundedCornerShape(5.dp)))
            Text(if(paused) "Paused" else ActionGate.activity.value,Modifier.padding(8.dp).weight(1f),color=H.ink, maxLines=1,fontSize=13.sp)
            Text("STUDIO  ↗", Modifier.clickable(onClick=studio).padding(10.dp),color=H.warm,fontWeight=FontWeight.Bold,fontSize=12.sp)
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
            TextButton(onClick=voice) { Text(if(talking) "End voice" else "Talk",color=H.lime) }
            TextButton(onClick={ ActionGate.paused.value = !paused }) { Text(if(paused) "Resume" else "Pause",color=H.body) }
            TextButton(onClick=stop) { Text("Stop",color=H.error) }
        }
    }
}

@Composable
private fun Section(title: String, description: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(H.surfaceContainer,RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text(title,color=H.ink,fontWeight=FontWeight.SemiBold,fontSize=18.sp)
        Text(description,color=H.body,fontSize=13.sp)
        content()
    }
}

@Composable
fun Studio(thread: String, close: () -> Unit, settings: () -> Unit, draft: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { Vault.prefs(ctx,"controls") }
    val providers = remember { AiProviders.load(ctx) }
    var chatOnly by remember { mutableStateOf(prefs.getBoolean("chatOnly:$thread", false)) }
    var photoTarget by remember { mutableStateOf("") }
    val photo = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null && ActionGate.appEnabled(ctx, photoTarget)) {
            val share = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setPackage(photoTarget).setType("image/*")
                .putExtra(android.content.Intent.EXTRA_STREAM,uri)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            try { ctx.startActivity(share) } catch (_: Exception) { J.toast(ctx,"Sharing unavailable in that app") }
        }
    }
    var chosen by remember { mutableStateOf(AiProviders.getActiveId(ctx)) }
    var fallback by remember { mutableStateOf(prefs.getString("fallback","").orEmpty()) }
    var backup by remember { mutableStateOf(prefs.getString("fallbackModel","").orEmpty()) }
    var memory by remember { mutableStateOf(prefs.getString("memory:$thread","").orEmpty()) }
    var apps by remember { mutableStateOf(prefs.getStringSet("apps", emptySet()).orEmpty().toSet()) }
    var pkg by remember { mutableStateOf("") }
    var workflows by remember { mutableStateOf(prefs.getStringSet("flows:$thread", emptySet()).orEmpty().toSet()) }
    var task by remember { mutableStateOf("") }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)) {
        Column(Modifier.fillMaxSize().background(H.bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal=16.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Agent studio",Modifier.weight(1f),color=H.ink,fontWeight=FontWeight.Bold,fontSize=24.sp)
                TextButton(onClick=close) { Text("Done",color=H.warm) }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Section("Connections","Direct chats use your selected provider. Check the model after switching.") {
                    providers.forEach { p ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(chosen == p.id, { chosen=p.id; AiProviders.setActiveId(ctx,p.id) })
                            Text(p.name,Modifier.weight(1f),color=H.ink)
                            TextButton(onClick={ AiProviders.delete(ctx,p.id); close() }) { Text("Remove",color=H.error) }
                        }
                    }
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Chat only · disable phone tools", Modifier.weight(1f), color=H.ink)
                        Switch(chatOnly, { chatOnly = it; prefs.edit().putBoolean("chatOnly:$thread",it).apply() })
                    }
                    Button(onClick=settings) { Text("Providers & permissions") }
                }
                Section("Backup provider","Optional. On network errors, rate limits or server errors, this provider receives the same chat, tool data, notes and attachment.") {
                    TextButton(onClick={ fallback=""; prefs.edit().remove("fallback").apply() }) { Text(if(fallback.isBlank()) "✓ Off" else "Turn off",color=H.warm) }
                    providers.filter { it.id != chosen }.forEach { p ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(fallback == p.id, { fallback=p.id; prefs.edit().putString("fallback",p.id).apply() })
                            Text(p.name,color=H.ink)
                        }
                    }
                    OutlinedTextField(backup,{ backup=it; prefs.edit().putString("fallbackModel",it.trim()).apply() },label={Text("Backup model ID")},singleLine=true)
                }
                Section("Memory","Saved on this phone for this chat. These notes go to the model with each Direct request.") {
                    OutlinedTextField(memory,{ memory=it.take(3000); prefs.edit().putString("memory:$thread",memory).apply() },Modifier.fillMaxWidth(),minLines=3,label={Text("Preferences and context")})
                    TextButton(onClick={ memory=""; prefs.edit().remove("memory:$thread").apply() }) { Text("Forget notes",color=H.error) }
                }
                Section("App access","Allow selected apps for screen reading, launching and notifications. Screen content may be shared with your provider. Avoid financial apps.") {
                    (Integrations.social.values + listOf("com.android.chrome","com.google.android.youtube") + apps).distinct().forEach { app ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(app,Modifier.weight(1f),color=H.body,fontSize=13.sp)
                            Switch(app in apps,{ apps=if(it) apps+app else apps-app; prefs.edit().putStringSet("apps",apps).apply() })
                        }
                    }
                    OutlinedTextField(pkg,{pkg=it.trim()},label={ Text("Another package name") },singleLine=true)
                    TextButton(onClick={ if(pkg.contains('.') && pkg!=ctx.packageName) { apps=apps+pkg; prefs.edit().putStringSet("apps",apps).apply(); pkg="" } }) { Text("Allow package",color=H.lime) }
                }
                Section("Workflows","Tap a saved workflow to review it in chat and send to run. Scheduling requires a relay.") {
                    OutlinedTextField(task,{task=it.take(2000)},label={Text("Steps in your own words")},minLines=2)
                    Button(enabled=task.isNotBlank(),onClick={ workflows=workflows+task.trim(); prefs.edit().putStringSet("flows:$thread",workflows).apply(); task="" }) { Text("Save workflow") }
                    workflows.sorted().forEach { flow ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(flow,Modifier.weight(1f).clickable{draft(flow)}.padding(8.dp),color=H.lime)
                            Column {
                                TextButton(onClick={draft("Create a relay schedule using schedule_create for this workflow. Ask me for time, timezone and repeat settings before saving. Workflow: $flow")}) { Text("Schedule",color=H.warm) }
                                TextButton(onClick={workflows=workflows-flow; prefs.edit().putStringSet("flows:$thread",workflows).apply()}) { Text("Delete",color=H.error) }
                            }
                        }
                    }
                }
                Section("Social drafts","Open the target app to finish sharing. Text support depends on the installed app.") {
                    Integrations.social.keys.forEach { app ->
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(app.replaceFirstChar { it.uppercase() },Modifier.weight(1f),color=H.ink)
                            TextButton(onClick={ draft("Prepare a $app draft using social_draft for this message: ") }) { Text("Draft",color=H.lime) }
                            TextButton(onClick={
                                photoTarget = Integrations.packageFor(app)
                                if (ActionGate.appEnabled(ctx,photoTarget)) photo.launch("image/*")
                                else J.toast(ctx,"Allow the app under App access first")
                            }) { Text("Photo",color=H.warm) }
                        }
                    }
                }
                Section("AI calls","Requires a configured voice relay and an allowed number. Calling charges apply. The assistant introduces itself and asks for consent.") {
                    TextButton(onClick={draft("Use ai_call for this number and purpose: ")}) { Text("Prepare a call",color=H.warm) }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
