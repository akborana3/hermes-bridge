# Hermes Bridge v10 — Dual mode: Hermes Relay OR Direct OpenAI-compatible AI

User: APK should have TWO ways to control the phone:
1. HERMES RELAY (existing) — connect to the relay WS, the Hermes agent controls the phone.
2. DIRECT AI (new) — the APK itself connects to ANY OpenAI-compatible endpoint and runs an
   on-device agent loop that controls the whole phone (observe→act→tool results→repeat).
   Presets: OpenRouter, Nous auth, Codex/OpenAI auth, Groq, Together, Mistral, Custom.
   Auto-fetch models (GET /models), searchable model picker, full provider CRUD.

## SHARED CONTRACT (both agents MUST use exactly; no cross-class dependency)
SharedPreferences file name: "ai_config" (Context.MODE_PRIVATE). Keys:
- "mode": String, "relay" (default) or "direct"
- "providers": String = JSON array [{"id","name","baseUrl","apiKey","authType"}]
- "active_provider_id": String
- "active_model": String
Provider presets (baseUrl, all OpenAI-compatible /chat/completions + /models, Bearer key):
- openrouter: https://openrouter.ai/api/v1
- nous: https://inference.nousresearch.com/v1
- openai (Codex): https://api.openai.com/v1
- groq: https://api.groq.com/openai/v1
- together: https://api.together.xyz/v1
- mistral: https://api.mistral.ai/v1
- custom: user-entered baseUrl
authType: "bearer" for all (API key). Note: real OAuth (Codex CLI login) is not feasible on-device;
use the provider's API key. Label the OpenAI preset "OpenAI / Codex" and Nous "Nous Research".
Existing broadcast object JauntyEvents (BridgeSupport.kt) ALREADY EXISTS — reuse its
ACTION_TOOL_STEP/ACTION_STREAM/ACTION_APPROVAL + EXTRA_DATA + KEY_* constants for UI events.
Local tool execution: CommandDispatcher().dispatch(id, action, params) -> JSONObject {id,ok,result|error}.

## AGENT A — Provider/Model config + Settings UI
OWN ONLY: new AiProviders.kt, new ModelFetcher.kt, SettingsActivity.kt. Do NOT edit MainActivity/PhoneAgent/PhoneTools/Prefs.kt/BridgeService/relay/manifest.
1. AiProviders.kt: data class Provider(id,name,baseUrl,apiKey,authType). Presets list above. CRUD load/save to "ai_config" providers JSON. getActive(ctx):Provider? reads active_provider_id. getMode(ctx)/setMode(ctx,mode). getActiveModel/setActiveModel. Helpers to add/update/delete.
2. ModelFetcher.kt: suspend/fun fetchModels(baseUrl,apiKey):List<String> — GET {baseUrl}/models with Authorization Bearer, parse data[].id, sort. Handle errors gracefully (return empty + error string). Use OkHttp (already a dep) or HttpURLConnection.
3. SettingsActivity.kt: new "AI CONTROL" section at top:
   - Mode toggle: "Hermes Relay" vs "Direct AI" (writes ai_config mode).
   - Provider list (chips/cards) with active highlighted; Add provider button.
   - Add/Edit provider dialog/card: name, baseUrl (prefill from preset dropdown), apiKey (password field), preset picker (OpenRouter/Nous/OpenAI-Codex/Groq/Together/Mistral/Custom).
   - "Fetch models" button → ModelFetcher → searchable model list (EditText filter + RecyclerView/LinearLayout of model rows); tap selects active_model. Show model count + loading + error states.
   - Delete provider. Jaunty card styling (panel #0C0C0F, radius 24, hairline, white pill primary).
4. Build until SUCCESSFUL; report md5 + exact AiProviders public API.

## AGENT B — On-device agent loop + MainActivity wiring
OWN ONLY: new PhoneAgent.kt, new PhoneTools.kt, MainActivity.kt. Do NOT edit Settings/AiProviders/ModelFetcher/Prefs.kt/BridgeService/relay/manifest. Read provider config DIRECTLY from "ai_config" SharedPreferences (do not depend on AiProviders class).
1. PhoneTools.kt: OpenAI function-calling schemas (JSONArray of {type:"function",function:{name,description,parameters}}) for the phone tools: observe, act{type,x,y,text,...}, open_app{pkg}, open_url{url}, tap_text{text}, screenshot, device_info, current_app, notifications, sms_send{to,body}, sms_list, call{number}, call_log, clipboard_read/write, volume, media, alarm, files_list, search_contacts, press_key, scroll. Mark sms_send/call/file_delete as destructive.
2. PhoneAgent.kt: object/class run(userText, ctx, listener). Loop (max 12 iters):
   - Read active provider+model from ai_config. If none, emit error answer.
   - messages = [system: "You control this Android phone via tools. Call observe before acting. Use act to tap/type. Be concise. Confirm destructive actions." , ...history, user].
   - POST {baseUrl}/chat/completions {model, messages, tools:PhoneTools.schemas, tool_choice:"auto"} with Bearer key (OkHttp). 
   - If response has tool_calls: for each, emit ACTION_TOOL_STEP(running), if destructive emit ACTION_APPROVAL and WAIT on pendingApproval[id] (CompletableDeferred/CountDownLatch) resolved by resolveApproval(id,allowed); if denied return tool result "denied by user". Else dispatch via CommandDispatcher, emit ACTION_TOOL_STEP(done/error), append assistant tool_calls msg + tool result msg, continue loop.
   - If final content (no tool_calls): emit ACTION_STREAM chunks (or one done) + ACTION_HERMES_MESSAGE final text; stop.
   - public fun resolveApproval(id:String, allowed:Boolean) completes the pending wait.
   - Run network on IO thread; post UI events on main.
3. MainActivity.kt: in send(text), read ai_config mode. If "direct": call PhoneAgent.run(text,...) instead of BridgeService.sendPhoneMessage; register approval card tap → PhoneAgent.resolveApproval. If "relay": existing path. Add a small mode indicator/toggle in chat-head (reads/writes ai_config mode). Keep all v9 UI (tool steps/stream/approval/presence) working for BOTH modes (PhoneAgent emits the same JauntyEvents broadcasts).
4. Build until SUCCESSFUL; report md5 + what you added + skips.

## Server
Direct mode bypasses the relay (phone→LLM directly). No relay change required for v10. Keep relay running for mode 1.

## Deliverable
Parent: combined build, verify both modes compile + strings, publish APK + source zip.
