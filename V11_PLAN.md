# Hermes Bridge v11 — OAuth (Nous/Codex), voice fix, professional UI, floating activity bubble, agentic

## ALREADY FIXED BY PARENT (do not redo)
- Relay/listener/auto-reply now run as systemd user services (Restart=always): hermes-bridge-relay/listener/autoreply. Relay no longer dies. /tts verified 200 + MP3 with device token. This was the root cause of "voice sometimes not working".

## OAuth constants (VERIFIED)
CODEX (OpenAI Codex CLI public client):
- client_id = app_EMoamEEZ73f0CkXaXp7hrann
- authorize = https://auth.openai.com/oauth/authorize
- token = https://auth.openai.com/oauth/token
- redirect_uri = http://localhost:1455/auth/callback
- scope = "openid profile email offline_access"
- PKCE S256; extra authorize params: id_token_add_organizations=true, codex_cli_simplified_flow=true, originator=codex_cli_rs
- After OAuth: access_token as Bearer; inference base = https://chatgpt.com/backend-api/codex (responses-style; note caveat). Refresh via grant_type=refresh_token.
NOUS (Portal PKCE):
- portal = https://portal.nousresearch.com ; authorize = {portal}/oauth/authorize ; token = {portal}/api/oauth/token
- client_id = user-entered, shape "agent:{instance_id}" (registered with Portal)
- scope = "agent_dashboard:access" ; PKCE S256 ; redirect must be http(s) ending /auth/callback (use loopback http://127.0.0.1:PORT/auth/callback)
- Refresh: grant_type=refresh_token + header x-nous-refresh-token. Inference base = https://inference.nousresearch.com/v1 (may also accept an API key; allow both).
GENERIC: any OpenAI-compatible provider via API key (Bearer) — already supported; keep.

## AGENT O — OAuth engine + provider auth UI
OWN ONLY: new OAuthEngine.kt, new OAuthLoopback.kt, AiProviders.kt, SettingsActivity.kt. Do NOT edit MainActivity/CharacterFace/OrbView/VoiceEngine/PhoneAgent/manifest/relay.
1. OAuthEngine.kt: PKCE S256 (verifier=b64url(random 64 bytes), challenge=b64url(sha256(verifier))), random state. buildAuthorizeUrl(provider). startLogin(ctx,provider): start OAuthLoopback on the redirect port, launch browser Intent.ACTION_VIEW(authorizeUrl). On callback code+state: verify state, POST token endpoint (grant_type=authorization_code, code, redirect_uri, client_id, code_verifier), parse access_token/refresh_token/expires_in, save into provider (apiKey=access_token, plus refreshToken/expiry fields). refreshIfNeeded(provider). Codex/Nous presets with the constants above.
2. OAuthLoopback.kt: tiny com.sun.net.httpserver.HttpServer (or ServerSocket) on 127.0.0.1:port serving /auth/callback, captures code+state, returns a small "You can close this" HTML, hands result to OAuthEngine, shuts down. Timeout ~180s.
3. AiProviders.kt: extend Provider with authType ("api_key"|"oauth_codex"|"oauth_nous"), refreshToken, tokenExpiry. Persist. Keep existing CRUD + presets; add codex/nous oauth presets.
4. SettingsActivity.kt: per-provider auth — for oauth_codex/oauth_nous show "Sign in" button (runs OAuthEngine.startLogin) + signed-in status + "Sign out"; for api_key show key field. Add provider type picker incl "OpenAI Codex (OAuth)", "Nous (OAuth)". Keep model fetch/search. Professional Jaunty styling.
5. Build until SUCCESSFUL; report md5 + public API.

## AGENT V — Voice reliability + agentic upgrades
OWN ONLY: VoiceEngine.kt, CaptureService.kt, PhoneAgent.kt, PhoneTools.kt. Do NOT edit Settings/AiProviders/MainActivity/CharacterFace/OrbView/manifest/relay.
1. VoiceEngine: relay is durable now, but harden: add Prefs-independent fallback flag via a new SharedPreferences key in file "bridge_prefs" is owned elsewhere — instead add local pref in VoiceEngine's own prefs file "voice_cfg" key "system_fallback" default TRUE. When relay AND direct both fail and system_fallback=true, speak via system TextToSpeech so audio ALWAYS plays (engine="system"); surface a subtle note. Fix mute-flag race (consume atomically). Make MediaPlayer robust: on prepare/error retry once, release cleanly. Keep strictVoice semantics for API-only users. Improve lastStatus() with fallbackUsed.
2. PhoneAgent agentic: add a visible planning/thinking trace (emit tool_step "Planning…" then steps), support multi-tool parallel-safe sequencing, a max-iterations guard with graceful summary, and continue long tasks across turns (keep conversation history in memory per session). Add tools: wait, find_nodes, scroll already exist — expose them in PhoneTools. Emit JauntyEvents.ACTION_TOOL_STEP/ACTION_STREAM for every step so UI + bubble show progress.
3. Build until SUCCESSFUL; report md5.

## AGENT U — Professional UI/UX + floating activity bubble
OWN ONLY: MainActivity.kt, CharacterFace.kt, OrbView.kt(BridgeUi), new FloatingBubbleService.kt, new BubbleView.kt. Do NOT edit Settings/AiProviders/VoiceEngine/PhoneAgent/manifest/relay. Reference /data/workspace/hermes-bridge/reference/jaunty/ + shipnotes (speaking-orb/signal-orb/iris). 
1. FloatingBubbleService.kt: a foreground Service using WindowManager + SYSTEM_ALERT_WINDOW to show a small draggable circular bubble near the screen edge WHEN the app is backgrounded and the agent is working. BubbleView.kt draws a mini CharacterFace + a tiny activity ring/label (thinking/working/speaking). Register JauntyEvents.ACTION_TOOL_STEP/ACTION_STREAM/ACTION_APPROVAL + poll BridgeRuntime.commandRunning/SpeechOutput.speaking to update. Tap bubble → reopen MainActivity. Show only while active; auto-hide when idle. Draggable, snaps to edge. Respect notches.
2. MainActivity: start/stop FloatingBubbleService appropriately (start when a task begins and app goes background; request overlay permission via Settings.ACTION_MANAGE_OVERLAY_PERMISSION if not granted). Professional polish: refined spacing/type scale, cleaner chat, subtle shipnotes-style accent (e.g. iris ring around the face while listening). Make it feel like a crafted product, not a template. Keep all v9/v10 functionality + dual mode.
3. CharacterFace/OrbView: minor professional refinements (smoother easing, cleaner badge), keep APIs.
4. Build until SUCCESSFUL; report md5. NOTE: parent will add manifest entries (SYSTEM_ALERT_WINDOW permission, FloatingBubbleService declaration with foregroundServiceType, OAuth loopback needs no manifest). Do NOT edit manifest.

## PARENT integration
Add manifest: SYSTEM_ALERT_WINDOW + FOREGROUND_SERVICE_SPECIAL_USE permissions, FloatingBubbleService declaration. Combined build, verify, publish APK + source zip.
